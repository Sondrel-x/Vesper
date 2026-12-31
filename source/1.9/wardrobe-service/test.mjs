import assert from 'node:assert/strict';
import test from 'node:test';
import {createPresence} from './server.mjs';

test('verified clients see the same outfit until leave or expiry',async()=>{
  let time=0;
  const alice='a'.repeat(32),bob='b'.repeat(32);
  const server=createPresence(async name=>({Alice:alice,Bob:bob})[name],()=>time);
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const post=async(path,data,key)=>{
    const r=await fetch('http://127.0.0.1:'+server.address().port+path,{method:'POST',
      headers:{authorization:'Bearer '+(key||'')},body:JSON.stringify(data)});
    return [r.status,await r.json()];
  };
  async function login(name){
    const [,ch]=await post('/challenge',{});
    const [status,res]=await post('/verify',{...ch,name});
    assert.equal(status,200);
    assert.equal((await post('/verify',{...ch,name}))[0],403);
    return res.token;
  }
  try{
    const a=await login('Alice'), b=await login('Bob');
    const observe=async()=> (await post('/sync',{style:'badge',players:[alice,bob]},b))[1].players;
    assert.equal((await post('/sync',{style:'ember',players:[]},'fake'))[0],401);
    await post('/sync',{style:'aurora',players:[]},a);
    assert.deepEqual(await observe(),{[alice]:'aurora',[bob]:'badge'});
    const outfit='twilight,luna,corona,comet';
    assert.equal((await post('/sync',{style:outfit,players:[]},a))[0],200);
    assert.equal((await observe())[alice],outfit);
    for(const style of ['tide,rose','no-such-item','corona,','badge,wisp']){
      assert.equal((await post('/sync',{style,players:[]},a))[0],400);
    }
    const extended='twilight,v104,v205,v319,v411,v519';
    const publish=(style,outfit)=>post('/sync',{catalog:2,style,outfit,players:[]},a);
    assert.equal((await publish('twilight',extended))[0],200);
    assert.equal((await observe())[alice],'twilight');
    const readNew=async()=> (await post('/sync',{catalog:2,style:'badge',outfit:'badge',players:[alice]},b))[1].players[alice];
    assert.equal(await readNew(),extended);
    assert.equal((await publish('badge','v411,v519'))[0],200);
    assert.equal((await observe())[alice],'badge');
    assert.equal(await readNew(),'v411,v519');
    assert.equal((await publish('badge','v411,v419'))[0],400);
    assert.equal((await publish('badge','v520'))[0],400);
    assert.equal((await publish('badge','nug_hoard,v411'))[0],400);
    assert.equal((await publish('nug_hoard','nug_hoard,v411'))[0],403);
    const wings=(wing,outfit='v411')=>post('/sync',{catalog:2,wingCollection:true,extraWing:wing,style:'badge',outfit,players:[]},a);
    for(let i=120;i<=132;i++) assert.equal((await wings('v'+i))[0],200);
    assert.equal(await readNew(),'v411');
    const [,seen]=await post('/sync',{catalog:2,wingCollection:true,style:'badge',outfit:'badge',players:[alice]},b);
    assert.equal(seen.players[alice],'v411,v132');
    assert.equal((await wings('v133'))[0],400);
    assert.equal((await wings('v120','v103'))[0],400);
    time+=46000;
    assert.deepEqual(await observe(),{[bob]:'badge'});
    await post('/sync',{style:'ember',players:[]},a);
    await post('/leave',{},a);
    assert.deepEqual(await observe(),{[bob]:'badge'});
    assert.equal((await post('/sync',{style:'badge',players:[]},a))[0],401);
  }finally{await new Promise(resolve=>server.close(resolve));}
});

test('signature capes are equip-restricted and visible to verified observers',async()=>{
  const ids={MC_NUG_MEG:'c0fc29e45e1e4e44a628d96b2453a396',RtgLight:'3ef326cef9b147389b231b1110fbe7f0',_Sondrel:'b0185053dbe74535983e6ce4be3919b2',Slwi:'3cbc5769407a44fba76febdabd0ba19b',Viewer:'f'.repeat(32)};
  const capes=['nug_hoard','rtg_crossroads','sondrel_void','slwi_rose'];
  const server=createPresence(async name=>ids[name]);
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const post=(path,data,token='')=>fetch('http://127.0.0.1:'+server.address().port+path,{method:'POST',headers:{authorization:'Bearer '+token},body:JSON.stringify(data)});
  try {
    const tokens={};
    for(const name of Object.keys(ids)){
      const challenge=await (await post('/challenge',{})).json();
      tokens[name]=(await (await post('/verify',{...challenge,name})).json()).token;
    }
    for(const [index,name] of Object.keys(ids).entries()){
      for(const [i,cape] of capes.entries()){
        const style=cape+',wisp';
        const resp=await post('/sync',{style,players:[]},tokens[name]);
        const allowed=name==='_Sondrel'||i===index;
        assert.equal(resp.status,allowed?200:403);
        if(allowed){
          const visible=await (await post('/sync',{style:'badge',players:[ids[name]]},tokens.Viewer)).json();
          assert.equal(visible.players[ids[name]],style);
        }
      }
    }
  } finally {await new Promise(resolve=>server.close(resolve));}
});

test('Windows, macOS, Android and iOS exchange outfits and badges in both directions',async()=>{
  const clients=['Windows','Mac','Android','iOS'];
  const ids=clients.map((_,i)=>String(i+1).repeat(32));
  const server=createPresence(async name=>ids[clients.indexOf(name)]);
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  async function post(path,body,key=''){
    const result=await fetch('http://127.0.0.1:'+server.address().port+path,{
      method:'POST',headers:{authorization:'Bearer '+key},body:JSON.stringify(body)});
    assert.equal(result.status,200);
    return result.json();
  }
  try{
    const keys=[], payloads=[], expected={};
    for(const [i,name] of clients.entries()){
      const check=await post('/challenge',{});
      const {token}=await post('/verify',{name,...check});
      keys.push(token);
      const outfit='v00'+i+',v20'+i+',v30'+i+',v40'+i+',v50'+i;
      const extraWing='v12'+i;
      expected[ids[i]]=outfit+','+extraWing;
      payloads.push({catalog:2,wingCollection:true,style:'badge',outfit,extraWing,players:ids});
      await post('/sync',payloads[i],token);
    }
    for(const i of keys.keys())assert.deepEqual((await post('/sync',payloads[i],keys[i])).players,expected);
    await post('/sync',{style:'badge',players:[]},keys[2]);
    expected[ids[2]]='badge';
    for(const i of [0,1,3])assert.deepEqual((await post('/sync',payloads[i],keys[i])).players,expected);
  }finally{await new Promise(resolve=>server.close(resolve));}
});

test('2.2 clients exchange full looks; 2.1 clients keep seeing legacy outfits',async()=>{
  const alice='a'.repeat(32),bob='b'.repeat(32),sondrel='b0185053dbe74535983e6ce4be3919b2';
  const server=createPresence(async name=>({Alice:alice,Bob:bob,_Sondrel:sondrel})[name]);
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const post=async(path,data,key='')=>{
    const r=await fetch('http://127.0.0.1:'+server.address().port+path,{method:'POST',headers:{authorization:'Bearer '+key},body:JSON.stringify(data)});
    return [r.status,await r.json()];
  };
  const login=async name=>{const [,ch]=await post('/challenge',{});return (await post('/verify',{...ch,name}))[1].token;};
  try{
    const a=await login('Alice'),b=await login('Bob'),s=await login('_Sondrel');
    const look='seraph_wings~v1~cf2eee6.-.-.ffe7a0~s95~p2,celestial_halo,twilight';
    const send=(key,extra)=>post('/sync',{catalog:2,wingCollection:true,style:'twilight',outfit:'twilight,v100',players:[alice,bob],...extra},key);
    const look2=look+'~f4~g0~x-2~z3~r-15~d12';
    assert.equal((await send(a,{look,look2}))[0],200);
    assert.deepEqual((await send(b,{look:'',look2:''}))[1].looks2,{[alice]:look2,[bob]:''});
    for(const bad of ['~f5','~g4','~x11','~z+1','~r123','~d-2','~d100','~q1','~h'.repeat(52)])
      assert.equal((await send(a,{look,look2:look+bad}))[0],400,bad);
    for(const bad of [null,42,'other',look+',twilight',Array(13).fill('a').join(',')])
      assert.equal((await send(a,{look,look2:bad}))[0],400);
    assert.equal((await send(a,{look,look2:'sondrel_void~f2'}))[0],403);
    assert.equal((await send(a,{look2}))[0],400);
    const ids=Array.from({length:12},(_,i)=>'id'+i);
    const large={players:Array(160).fill(alice),look:ids.map(id=>id+'~h'.repeat(17)).join(','),
      look2:ids.map(id=>id+'~h'.repeat(47)+(id==='id0'?'':'~h')).join(','),emote:'a'.repeat(24)};
    assert.equal((await send(b,large))[0],200);
    assert.equal((await send(b,{...large,look2:large.look2+'~h'.repeat(5)}))[0],400);
    assert.equal((await send(b,{...large,pad:' '.repeat(1000)}))[0],413);
    const [,fresh]=await send(b,{look:''});
    assert.equal(fresh.looks2,undefined);
    assert.equal(fresh.looks[alice],look);
    assert.equal(fresh.players[alice],'twilight,v100');
    assert.equal(fresh.looks[bob],'');
    const [,old]=await post('/sync',{catalog:2,wingCollection:true,style:'badge',outfit:'badge',players:[alice]},b);
    assert.equal(old.looks,undefined);
    assert.equal(old.players[alice],'twilight,v100');
    for(const bad of ['Seraph','a~zz','x'.repeat(481),Array(13).fill('a').join(','),'a~c12345','a,,b',42])
      assert.equal((await send(a,{look:bad}))[0],400,String(bad));
    assert.equal((await send(a,{look:'sondrel_void'}))[0],403);
    assert.equal((await send(s,{look:'sondrel_void~h'}))[0],200);
    assert.equal((await send(a,{look,emote:'wave'}))[0],200);
    assert.equal((await send(b,{look:'',look2:''}))[1].looks2[alice],undefined);
    assert.equal((await send(b,{look:''}))[1].emotes[alice],'wave');
    assert.equal((await send(a,{look,emote:''}))[0],200);
    assert.equal((await send(b,{look:''}))[1].emotes[alice],undefined);
    for(const bad of ['Wave','w'.repeat(25),'../x',7])
      assert.equal((await send(a,{look,emote:bad}))[0],400,String(bad));
  }finally{await new Promise(resolve=>server.close(resolve));}
});

async function socialFixture(t) {
  let time = 0;
  const ids = Array.from({length:52}, (_,i) => (i+1).toString(16).padStart(32,'0'));
  const server = createPresence(async name => ids[Number(name.slice(1))], () => time);
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve));
  t.after(() => new Promise(resolve => server.close(resolve)));
  const keys = [];
  async function post(i,path,data={},expected=200) {
    const response = await fetch('http://127.0.0.1:'+server.address().port+path,{
      method:'POST',headers:{authorization:'Bearer '+(keys[i] || '')},body:JSON.stringify(data)});
    const body = await response.json();
    assert.equal(response.status,expected,i+' '+path);
    if (expected !== 200) assert.deepEqual(body,{});
    return body;
  }
  async function login(i) {
    const challenge = await post(i,'/challenge');
    keys[i] = (await post(i,'/verify',{...challenge,name:'P'+i})).token;
  }
  const poll = (i,friends=[],extra={},expected=200) => post(i,'/social/presence',{
    v:1,platform:'windows',status:'online',server:null,shareServer:false,
    friends:friends.map(j => ids[j]),...extra},expected);
  const act = (i,path,j,expected) => post(i,path,{uuid:ids[j]},expected);
  const join = (i,party,accept=true,expected) => post(i,'/party/respond',{party,accept},expected);
  async function group(count) {
    const others = Array.from({length:count-1},(_,i)=>i+1);
    await poll(0,others);
    const {id} = await post(0,'/party/create');
    for (const i of others) {
      await poll(i,[0]);
      await act(0,'/party/invite',i);
      await join(i,id);
    }
    return id;
  }
  for (let i=0;i<3;i++) await login(i);
  return {ids,login,post,poll,act,join,group,advance:ms=>{time+=ms;}};
}

test('only mutual friends see shared servers, until heartbeat expiry or logout',async t=>{
  const {poll,post,ids,advance}=await socialFixture(t);
  const shared={platform:'ios',status:'in-game',server:'mc.example:25565',shareServer:true};
  await poll(0,[],shared);
  assert.deepEqual(await poll(1,[0]),{v:1,friends:[],requests:[],outgoing:[],invites:[],party:null});
  await poll(0,[1],shared);
  advance(44999);
  assert.deepEqual((await poll(1,[0])).friends,[{uuid:ids[0],name:'P0',status:'in-game',server:shared.server}]);
  advance(1);
  assert.deepEqual((await poll(1,[0])).friends,[]);
  await poll(0,[1],shared);
  await post(0,'/leave');
  assert.deepEqual((await poll(1,[0])).friends,[]);
});

test('requests require online targets, support decline, reciprocal removal and acceptance',async t=>{
  const {poll,post,act,ids}=await socialFixture(t);
  const send=(i,j,status)=>act(i,'/social/request',j,status);
  const answer=accept=>post(1,'/social/respond',{uuid:ids[0],accept});
  await poll(0);
  await send(0,1,404);
  await poll(1);
  await send(0,1);
  assert.deepEqual((await poll(0)).outgoing,[ids[1]]);
  assert.deepEqual((await poll(1)).requests,[{uuid:ids[0],name:'P0'}]);
  await answer(false);
  assert.deepEqual((await poll(0)).outgoing,[]);
  await send(0,1);
  await send(1,0);
  await act(1,'/social/remove',0);
  const snapshot=await poll(0);
  assert.deepEqual([snapshot.outgoing,snapshot.requests],[[],[]]);
  await send(0,1);
  await answer(true);
  for(const i of [1,0]) assert.deepEqual((await poll(i)).friends,
    [{uuid:ids[1-i],name:'P'+(1-i),status:'online'}]);
  await poll(1,[0]);
  assert.equal((await poll(0,[1])).friends.length,1);
  await act(1,'/social/remove',0);
  assert.deepEqual((await poll(0,[1])).friends,[]);
});

test('pending requests last 24 hours across sessions',async t=>{
  const {poll,login,act,advance}=await socialFixture(t);
  await poll(1);
  await act(0,'/social/request',1);
  advance(86400000-1);
  await login(1);
  assert.equal((await poll(1)).requests.length,1);
  advance(1);
  assert.deepEqual((await poll(1)).requests,[]);
});

test('party invites require mutual friends and expire after five minutes',async t=>{
  const {poll,post,act,ids,advance,join}=await socialFixture(t);
  await poll(0,[1]);
  await poll(1);
  const {id}=await post(0,'/party/create');
  await post(0,'/party/create',{},403);
  await act(0,'/party/invite',1,403);
  await poll(1,[0]);
  await act(0,'/party/invite',1);
  assert.deepEqual((await poll(1,[0])).invites,[{party:id,from:{uuid:ids[0],name:'P0'},expires:300000}]);
  await join(2,id,true,404);
  await join(1,id,false);
  assert.deepEqual((await poll(0,[1])).party.invited,[]);
  await act(0,'/party/invite',1);
  for(let i=0;i<10;i++){advance(30000);assert.equal((await poll(0,[1])).party.id,id);}
  await join(1,id,true,404);
  assert.deepEqual((await poll(1)).invites,[]);
  advance(45000);
  assert.equal((await poll(0)).party,null);
});

test('leader server is visible only within party and visibility follows promotion',async t=>{
  const {poll,group,act,post,ids}=await socialFixture(t);
  await group(3);
  const game={status:'in-game',server:'play.example'};
  await poll(0,[1,2],game);
  await poll(1,[0],game);
  const view=await poll(2,[0]);
  assert.equal(view.friends[0].server,undefined);
  assert.deepEqual(view.party.members.map(m=>m.server),[game.server,undefined,undefined]);
  await act(1,'/party/promote',2,403);
  await act(0,'/party/promote',1);
  const party=(await poll(2,[0])).party;
  assert.equal(party.leader,ids[1]);
  assert.deepEqual(party.members.map(m=>m.server),[undefined,game.server,undefined]);
  await act(0,'/party/kick',2,403);
  await act(1,'/party/kick',2);
  assert.equal((await poll(2)).party,null);
  await post(0,'/party/disband',{},403);
  await post(1,'/party/disband');
  assert.equal((await poll(0)).party,null);
});

test('leaving and changing parties transfer leadership in join order',async t=>{
  const {group,post,poll,ids,act,join}=await socialFixture(t);
  await group(3);
  await post(0,'/party/leave');
  assert.equal((await poll(2,[0])).party.leader,ids[1]);
  const {id}=await post(0,'/party/create');
  await act(0,'/party/invite',1);
  await join(1,id);
  assert.equal((await poll(2)).party.leader,ids[2]);
  assert.equal((await poll(1)).party.id,id);
});

test('eight pending invites and eight members maximum, failed join preserves old party',async t=>{
  const {post,poll,ids,act,join,login}=await socialFixture(t);
  const others=ids.slice(1,10).map((_,i)=>i+1);
  await poll(0,others);
  const {id}=await post(0,'/party/create');
  for(const i of others){
    if(i>=3) await login(i);
    await poll(i,[0]);
    await act(0,'/party/invite',i,i===9?409:200);
  }
  for(let i=1;i<=7;i++) await join(i,id);
  const old=await post(8,'/party/create');
  await join(8,id,true,409);
  assert.equal((await poll(8)).party.id,old.id);
  assert.equal((await poll(0)).party.members.length,8);
});

test('social authentication, field validation and body limits',async t=>{
  const {poll,post,ids}=await socialFixture(t);
  await poll(99,[],{},401);
  await post(99,'/party/create',{},401);
  for(const extra of [{v:2},{platform:'other'},{status:'offline'},{shareServer:1},{friends:[null]},
      {friends:Array(151).fill(ids[1])},{server:'https://example.org'},{server:'mc:65536'},
      {server:'x'.repeat(256)},{server:42}]) await poll(0,[],extra,400);
  await post(0,'/social/request',{uuid:[ids[1]]},400);
  await post(0,'/social/respond',{uuid:ids[1],accept:1},400);
  await post(0,'/party/respond',{party:'bad',accept:true},400);
  await poll(0,[],{padding:'x'.repeat(9000)});
  await poll(0,[],{padding:'x'.repeat(16384)},413);
  await post(0,'/sync',{style:'badge',players:[],padding:'x'.repeat(9000)},413);
});

test('outgoing request limit frees a slot on cancellation',async t=>{
  const {poll,act,login,advance}=await socialFixture(t);
  for(let i=1;i<=51;i++){
    if(i>=3) await login(i);
    if(i===40) advance(60000); // reset per-IP quota, keep pending requests
    await poll(i);
    await act(0,'/social/request',i,i===51?429:200);
  }
  assert.equal((await poll(0)).outgoing.length,50);
  await act(0,'/social/remove',1);
  await act(0,'/social/request',51);
});

test('offline party members retain a name but no stale server',async t=>{
  const {poll,advance,group,ids}=await socialFixture(t);
  await group(2);
  await poll(0,[1],{server:'mc.example',status:'in-game'});
  advance(30000);
  await poll(1,[0]);
  advance(15000);
  const view=await poll(1,[0]);
  assert.deepEqual(view.friends,[]);
  assert.deepEqual(view.party.members[0],{uuid:ids[0],name:'P0',status:'offline'});
});
