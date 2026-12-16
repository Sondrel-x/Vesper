import http from 'node:http';
import { randomBytes } from 'node:crypto';

const token = () => randomBytes(32).toString('hex');
const uuid = /^[a-f0-9]{32}$/;
const owners = new Map([['slwi_rose','3cbc5769407a44fba76febdabd0ba19b'],['nug_hoard', 'c0fc29e45e1e4e44a628d96b2453a396'], ['rtg_crossroads', '3ef326cef9b147389b231b1110fbe7f0'], ['sondrel_void', 'b0185053dbe74535983e6ce4be3919b2']]);
const slots = [
  ['slwi_rose','nug_hoard', 'rtg_crossroads', 'sondrel_void','sin_greed','sin_wrath','sin_envy','sin_pride','sin_lust','sin_gluttony','sin_sloth','twilight','tide','solstice','rose','midnight','summit'],
  ['luna','koi','prism','jay'], ['aurora','ember','corona','binary'], ['frost','petal','comet','wisp']
];
const expandedSlots = Array.from({length:6}, (_, group) =>
  Array.from({length:20}, (_, index) => 'v'+group+String(index).padStart(2,'0')));
function validStyle(style, expanded=false) {
  if (style === 'badge') return true;
  if (typeof style !== 'string' || style.length > 64) return false;
  const groups = style.split(',').map(id => expandedSlots.findIndex((extra, i) => slots[i]?.includes(id) || (expanded && extra.includes(id))));
  return !groups.includes(-1) && new Set(groups).size === groups.length;
}
// Full outfits from Vesper 2.2: comma-separated pieces with customisation options. The service only
// checks shape and ownership; clients validate pieces against their own catalog and clamp options.
const lookToken = /^[a-z0-9_]{1,32}(?:~(?:v\d{1,2}|c(?:[0-9a-f]{6}|-)(?:\.(?:[0-9a-f]{6}|-)){0,3}|s\d{2,3}|y-?\d|p\d|a\d|h))*$/;
function validLook(look) {
  if (look === undefined) return true;
  if (typeof look !== 'string' || look.length > 480) return false;
  if (look === '') return true;
  const tokens = look.split(',');
  return tokens.length <= 12 && tokens.every(t => t.length <= 64 && lookToken.test(t));
}
const lookIds = look => (look || '').split(',').filter(Boolean).map(t => t.split('~')[0]);
const fail = status => { throw Object.assign(new Error(), { status }); };

export function createPresence(verify = verifyMinecraft, now = Date.now) {
  const challenges = new Map(), sessions = new Map(), online = new Map(), rate = new Map();
  function prune() {
    for (const map of [challenges, sessions, online, rate])
      for (const [key, value] of map) if (value.until <= now()) map.delete(key);
  }
  const timer = setInterval(prune, 30000).unref();
  const server = http.createServer(async (req, res) => {
    function reply(status, body) {
      res.writeHead(status, {'content-type':'application/json', 'cache-control':'no-store'});
      res.end(JSON.stringify(body));
    }
    try {
      if (req.method === 'GET' && req.url === '/health') return reply(200,{version:'2.2',catalog:2,looks:true,emotes:true});
      if (req.method !== 'POST') fail(405);
      const ip = req.socket.remoteAddress;
      let quota = rate.get(ip);
      if (!quota || quota.until <= now()) {
        quota = {count:0, until:now()+60000}; rate.set(ip, quota);
      }
      if (++quota.count > 180) fail(429);
      let body = '';
      for await (const chunk of req) {
        if (body.length + chunk.length > 8192) fail(413);
        body += chunk;
      }
      let data;
      try { data = JSON.parse(body); } catch { fail(400); }
      if (!data || typeof data !== 'object') fail(400);
      if (req.url === '/challenge') {
        if (challenges.size >= 10000) fail(429);
        const nonce = randomBytes(20).toString('hex');
        challenges.set(nonce, {until:now()+45000});
        return reply(200,{nonce});
      }
      if (req.url === '/verify') {
        const ch = challenges.get(data.nonce);
        if (!ch || ch.until <= now() || !/^[a-zA-Z0-9_]{1,16}$/.test(data.name)) fail(403);
        challenges.delete(data.nonce);
        const id = await verify(data.name, data.nonce);
        if (typeof id !== 'string' || !uuid.test(id)) fail(403);
        if (sessions.size >= 20000) fail(429);
        const key = token();
        sessions.set(key,{id,until:now()+3600000});
        return reply(200,{token:key});
      }
      const key = (req.headers.authorization || '').replace(/^Bearer /,'');
      const session = sessions.get(key);
      if (!session || session.until <= now()) fail(401);
      if (req.url === '/leave') {
        if (online.get(session.id)?.key === key) online.delete(session.id);
        sessions.delete(key); return reply(200,{});
      }
      if (req.url !== '/sync') fail(404);
      if (!validStyle(data.style) || !Array.isArray(data.players) || data.players.length > 160 ||
          data.players.some(id => typeof id !== 'string' || !uuid.test(id))) fail(400);
      const outfit=data.catalog===2 ? data.outfit : data.style;
      if (!validStyle(outfit,true)) fail(400);
      const legacy=outfit.split(',').filter(id=>slots.some(group=>group.includes(id))).join(',') || 'badge';
      if (legacy!==data.style) fail(400);
      if (!validLook(data.look)) fail(400);
      if (data.emote !== undefined && (typeof data.emote !== 'string' || !/^[a-z_]{0,24}$/.test(data.emote))) fail(400);
      if (lookIds(data.look).some(id => owners.has(id) && owners.get(id)!==session.id && owners.get('sondrel_void')!==session.id)) fail(403);
      if (outfit.split(',').some(id => owners.has(id) && owners.get(id)!==session.id && owners.get('sondrel_void')!==session.id)) fail(403);
      let fullOutfit=outfit;
      if(data.extraWing!==undefined){
        if(data.catalog!==2 || data.wingCollection!==true || typeof data.extraWing!=='string' ||
           !/^v1(?:2[0-9]|3[0-2])$/.test(data.extraWing) ||
           outfit.split(',').some(id=>expandedSlots[1].includes(id)||slots[1].includes(id))) fail(400);
        fullOutfit=outfit==='badge'?data.extraWing:outfit+','+data.extraWing;
        if(fullOutfit.length>64) fail(400);
      }
      online.set(session.id,{style:data.style,outfit,fullOutfit,look:typeof data.look==='string'?data.look:undefined,emote:data.emote||'',key,until:now()+45000});
      const players = {}, looks = {}, emotes = {};
      for (const id of data.players) {
        const p = online.get(id);
        if (!p || p.until <= now()) continue;
        players[id] = data.catalog===2 ? (data.wingCollection===true?p.fullOutfit:p.outfit) : p.style;
        if (data.look !== undefined && p.look !== undefined) looks[id] = p.look;
        if (data.look !== undefined && p.emote) emotes[id] = p.emote;
      }
      reply(200, data.look !== undefined ? {players, looks, emotes} : {players});
    } catch (error) { reply(error.status || 503,{}); }
  });
  server.on('close',()=>clearInterval(timer));
  return server;
}
async function verifyMinecraft(name, serverId) {
  const url = new URL('https://sessionserver.mojang.com/session/minecraft/hasJoined');
  url.search = new URLSearchParams({username:name,serverId});
  const result = await fetch(url,{redirect:'error', signal:AbortSignal.timeout(7000)});
  if (result.status !== 200) return null;
  const profile = await result.json();
  return profile.name?.toLowerCase() === name.toLowerCase() ? profile.id : null;
}
if (process.argv[1] && import.meta.url === (await import('node:url')).pathToFileURL(process.argv[1]).href)
  createPresence().listen(Number(process.env.PORT || 8787),process.env.HOST || '127.0.0.1');
