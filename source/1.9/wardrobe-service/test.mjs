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
    assert.equal((await send(a,{look}))[0],200);
    const [,fresh]=await send(b,{look:''});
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
    assert.equal((await send(b,{look:''}))[1].emotes[alice],'wave');
    assert.equal((await send(a,{look,emote:''}))[0],200);
    assert.equal((await send(b,{look:''}))[1].emotes[alice],undefined);
    for(const bad of ['Wave','w'.repeat(25),'../x',7])
      assert.equal((await send(a,{look,emote:bad}))[0],400,String(bad));
  }finally{await new Promise(resolve=>server.close(resolve));}
});
