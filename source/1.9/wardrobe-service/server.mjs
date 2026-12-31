import http from 'node:http';
import { isIPv6 } from 'node:net';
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
const option = /v\d{1,2}|c(?:[0-9a-f]{6}|-)(?:\.(?:[0-9a-f]{6}|-)){0,3}|s\d{2,3}|y-?\d|p\d|a\d|h/;
const piecePattern = options => new RegExp('^[a-z0-9_]{1,32}(?:~(?:'+options+'))*$');
const lookToken = piecePattern(option.source);
const look2Token = piecePattern(option.source+'|'+/f[0-4]|g[0-3]|x-?\d|z-?\d|r-?\d{1,2}|d\d{1,2}/.source);
function validLook(look, smooth=false) {
  if (look === undefined) return true;
  if (typeof look !== 'string' || look.length > (smooth ? 1200 : 480)) return false;
  if (look === '') return true;
  const tokens = look.split(',');
  return tokens.length <= 12 && tokens.every(t => t.length <= (smooth ? 110 : 64) && (smooth ? look2Token : lookToken).test(t));
}
const lookIds = look => (look || '').split(',').filter(Boolean).map(t => t.split('~')[0]);
const fail = status => { throw Object.assign(new Error(), { status }); };

const validId = id => typeof id === 'string' && uuid.test(id);
function validServer(value) {
  if (value === null) return true;
  if (typeof value !== 'string' || value.length > 255) return false;
  const match = /^(\[[\da-f:.]+\]|[a-z0-9.-]+)(?::(\d{1,5}))?$/i.exec(value);
  if (!match || (match[2] && (+match[2] < 1 || +match[2] > 65535))) return false;
  const host = match[1];
  if (host.startsWith('[')) return isIPv6(host.slice(1,-1));
  return host.split('.').every(label => /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/i.test(label));
}

function createSocial() {
  const live = new Map(), incoming = new Map(), outgoing = new Map(), accepted = new Map();
  const parties = new Map(), membership = new Map(), invites = new Map();

  function put(index, owner, id, value) {
    if (!index.has(owner)) index.set(owner, new Map());
    index.get(owner).set(id, value);
  }
  function drop(index, owner, id) {
    const entries = index.get(owner);
    if (entries?.delete(id) && !entries.size) index.delete(owner);
  }
  function cancel(from, to) {
    drop(outgoing, from, to);
    drop(incoming, to, from);
  }
  function revoke(p, id) {
    p.invited.delete(id);
    drop(invites, id, p.id);
  }
  function disband(p) {
    for (const id of p.members.keys()) membership.delete(id);
    for (const id of p.invited.keys()) revoke(p, id);
    parties.delete(p.id);
  }
  function leave(id) {
    const p = membership.get(id);
    if (!p) return;
    membership.delete(id);
    p.members.delete(id);
    if (!p.members.size) disband(p);
    else if (p.leader === id) p.leader = p.members.keys().next().value;
  }

  // Check deadlines synchronously too, including before a returning heartbeat.
  function handle(path, data, {id, name}, key, time) {
    const active = who => live.get(who)?.until > time;
    function current(p) {
      if (!p) return;
      if (![...p.members.keys()].some(active) && p.grace <= time) {
        disband(p);
        return;
      }
      for (const [who, invite] of p.invited) if (invite.expires <= time) revoke(p, who);
      return p;
    }
    if (path === 'prune') {
      for (const p of parties.values()) current(p);
      for (const who of live.keys()) if (!active(who)) live.delete(who);
      for (const [from, list] of outgoing)
        for (const [to, r] of list) if (r.until <= time) cancel(from, to);
      for (const [who, list] of accepted)
        for (const [other, r] of list) if (r.until <= time) drop(accepted, who, other);
      return;
    }
    if (path === '/leave') {
      if (live.get(id)?.key === key) live.delete(id);
      return;
    }
    if (Array.isArray(data)) fail(400);
    const p = current(membership.get(id));
    const other = data.uuid;
    function target() {
      if (!validId(other) || other === id) fail(400);
    }
    function lists(a, b) {
      return live.get(a)?.friends.has(b) || accepted.get(a)?.get(b)?.until > time;
    }
    const mutual = who => active(id) && active(who) && lists(id, who) && lists(who, id);
    function player(uuid, fallback, leader = false) {
      const record = active(uuid) && live.get(uuid);
      if (!record) return {uuid, name:fallback, status:'offline'};
      const result = {uuid, name:record.name, status:record.status};
      if (record.server && (leader || record.shareServer)) result.server = record.server;
      return result;
    }
    function requireLeader() {
      if (p?.leader !== id) fail(403);
    }
    const sent = outgoing.get(id), received = incoming.get(id);
    for (const [to, r] of sent || []) if (r.until <= time) cancel(id, to);
    for (const [from, r] of received || []) if (r.until <= time) cancel(from, id);

    switch (path) {
      case '/social/presence': {
        const {v, platform, status, server, shareServer, friends} = data;
        if (v !== 1 || !['windows','macos','linux','android','ios'].includes(platform) ||
            !['online','in-game','idle'].includes(status) || !validServer(server) ||
            typeof shareServer !== 'boolean' || !Array.isArray(friends) || friends.length > 150 ||
            !friends.every(validId)) fail(400);
        if (p) p.grace = time;
        const local = new Set(friends);
        local.delete(id);
        // Bridge acceptance to each client's next poll independently.
        const additions = accepted.get(id);
        for (const [who, r] of additions || []) if (r.until > time) local.add(who);
        accepted.delete(id);
        live.set(id, {key, name, platform, status, server, shareServer, friends:local, until:time+45000});
        const visible = [];
        for (const who of local) {
          if (mutual(who)) visible.push(player(who));
          else if (additions?.get(who)?.until > time && !active(who))
            visible.push(player(who, additions.get(who).name));
        }
        const pending = [];
        for (const party of invites.get(id)?.values() || []) {
          const invite = current(party)?.invited.get(id);
          if (invite) pending.push(invite);
        }
        // Future chat uses separate routes, leaving the v1 snapshot unchanged.
        return {v, friends:visible,
          requests:Array.from(received || [], ([uuid,r]) => ({uuid,name:r.name})),
          outgoing:[...sent?.keys() || []], invites:pending,
          party:p ? {id:p.id, leader:p.leader,
            members:Array.from(p.members, ([who,n]) => player(who,n,who === p.leader)),
            invited:[...p.invited.keys()]} : null};
      }
      case '/social/request': {
        target();
        if (!active(other)) fail(404);
        if (mutual(other) || sent?.has(other)) fail(409);
        if (sent?.size >= 50) fail(429);
        const request = {name, until:time+86400000};
        put(outgoing,id,other,request);
        put(incoming,other,id,request);
        break;
      }
      case '/social/respond':
        target();
        if (typeof data.accept !== 'boolean') fail(400);
        if (!received?.has(other)) fail(404);
        if (data.accept) {
          if (!active(id) || !active(other)) fail(404);
          const until = time+86400000;
          put(accepted,id,other,{name:live.get(other).name,until});
          put(accepted,other,id,{name,until});
          cancel(id,other);
        }
        cancel(other,id);
        break;
      case '/social/remove':
        target();
        cancel(id,other);
        cancel(other,id);
        drop(accepted,id,other);
        drop(accepted,other,id);
        live.get(id)?.friends.delete(other);
        break;
      case '/party/create': {
        if (p) fail(403);
        const party = {id:token(), grace:active(id) ? time : time+45000, leader:id, members:new Map([[id,name]]), invited:new Map()};
        parties.set(party.id,party);
        membership.set(id,party);
        return {id:party.id};
      }
      case '/party/invite':
        target();
        requireLeader();
        if (!active(other)) fail(404);
        if (!mutual(other)) fail(403);
        if (p.members.has(other) || p.invited.has(other) || p.members.size >= 8 || p.invited.size >= 8) fail(409);
        p.invited.set(other,{party:p.id,from:{uuid:id,name},expires:time+300000});
        put(invites,other,p.id,p);
        break;
      case '/party/respond': {
        if (typeof data.party !== 'string' || !/^[a-f0-9]{64}$/.test(data.party) ||
            typeof data.accept !== 'boolean') fail(400);
        const next = current(parties.get(data.party));
        if (!next?.invited.has(id)) fail(404);
        if (data.accept) {
          if (next.members.size >= 8) fail(409);
          leave(id);
          next.members.set(id,name);
          membership.set(id,next);
        }
        revoke(next,id);
        break;
      }
      case '/party/leave':
        leave(id);
        break;
      case '/party/kick':
      case '/party/promote':
        target();
        requireLeader();
        if (!p.members.has(other)) fail(404);
        if (path === '/party/kick') leave(other);
        else p.leader = other;
        break;
      case '/party/disband':
        requireLeader();
        disband(p);
        break;
      default: fail(404);
    }
    return {};
  }
  return handle;
}

export function createPresence(verify = verifyMinecraft, now = Date.now) {
  const social = createSocial();
  const challenges = new Map(), sessions = new Map(), online = new Map(), rate = new Map();
  function prune() {
    social('prune', {}, {}, null, now());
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
      const isSocial = req.url.startsWith('/social/') || req.url.startsWith('/party/');
      let body = '', bytes = 0;
      for await (const chunk of req) {
        bytes += chunk.length;
        if (bytes > (isSocial ? 16384 : 8192)) fail(413);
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
        sessions.set(key,{id,name:String(data.name),until:now()+3600000});
        return reply(200,{token:key});
      }
      const key = (req.headers.authorization || '').replace(/^Bearer /,'');
      const session = sessions.get(key);
      if (!session || session.until <= now()) fail(401);
      if (isSocial) return reply(200,social(req.url,data,session,key,now()));
      if (req.url === '/leave') {
        social(req.url,data,session,key,now());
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
      if (!validLook(data.look) || !validLook(data.look2,true)) fail(400);
      if (data.emote !== undefined && (typeof data.emote !== 'string' || !/^[a-z_]{0,24}$/.test(data.emote))) fail(400);
      const ids=lookIds(data.look), ids2=lookIds(data.look2);
      if (ids.concat(ids2).some(id => owners.has(id) && owners.get(id)!==session.id && owners.get('sondrel_void')!==session.id)) fail(403);
      if (data.look2 !== undefined && (data.look === undefined || ids.sort().join() !== ids2.sort().join())) fail(400);
      if (outfit.split(',').some(id => owners.has(id) && owners.get(id)!==session.id && owners.get('sondrel_void')!==session.id)) fail(403);
      let fullOutfit=outfit;
      if(data.extraWing!==undefined){
        if(data.catalog!==2 || data.wingCollection!==true || typeof data.extraWing!=='string' ||
           !/^v1(?:2[0-9]|3[0-2])$/.test(data.extraWing) ||
           outfit.split(',').some(id=>expandedSlots[1].includes(id)||slots[1].includes(id))) fail(400);
        fullOutfit=outfit==='badge'?data.extraWing:outfit+','+data.extraWing;
        if(fullOutfit.length>64) fail(400);
      }
      online.set(session.id,{style:data.style,outfit,fullOutfit,look:data.look,look2:data.look2,emote:data.emote||'',key,until:now()+45000});
      const players = {}, looks = {}, looks2 = data.look2 === undefined ? undefined : {}, emotes = {};
      for (const id of data.players) {
        const p = online.get(id);
        if (!p || p.until <= now()) continue;
        players[id] = data.catalog===2 ? (data.wingCollection===true?p.fullOutfit:p.outfit) : p.style;
        if (data.look !== undefined && p.look !== undefined) looks[id] = p.look;
        if (looks2 && p.look2 !== undefined) looks2[id] = p.look2;
        if (data.look !== undefined && p.emote) emotes[id] = p.emote;
      }
      reply(200, data.look !== undefined ? {players, looks, looks2, emotes} : {players});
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
