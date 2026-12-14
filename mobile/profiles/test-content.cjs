// Run with: node mobile/profiles/test-content.cjs
// Exercises the actual shared profile-editor script with a mocked DOM, native
// bridge and Modrinth API. Does not substitute for physical-device tests.
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const assert = require('node:assert/strict');
const html = readFileSync(join(__dirname,'content.html'),'utf8');
const script = html.split('<script>')[1].split('</script>')[0];

class Element {
  constructor() { this.children=[];this.dataset={};this.value='';this.textContent=''; }
  append(...nodes) { this.children.push(...nodes); }
  replaceChildren(...nodes) { this.children=nodes; }
  setAttribute(key,value) { this[key]=value; }
  get lastElementChild() { return this.children.at(-1); }
}
async function test() {
  const ids=Object.fromEntries(['themeChoice','palette','savedColors','saveColors','title','versionLabel','modsTab','packsTab','modeLabel','installed','browse','importFile','kind','query','status','items'].map(id=>[id,new Element()]));
  ids.kind.value='mods';
  const document={documentElement:{style:{setProperty(){}}},getElementById:id=>ids[id],createElement:()=>new Element(),querySelectorAll:()=>Object.values(ids)};
  const state={mods:['base.jar','off.jar.disabled'],resourcepacks:['texture.zip'],catalog:{addon:{file:'addon.jar',deps:'support'},support:{file:'support.jar',deps:''}},calls:[]};
  const window={};
  window.Vesper={send(json) {
    const m=JSON.parse(json), local=state[m.folder];state.calls.push(m);
    let value=true;
    switch(m.action) {
      case 'theme': state.palette=m.palette;break;
      case 'profile': value={name:'Test',game:'1.21.11'};break;
      case 'list': value=[...local];break;
      case 'builtins': value=state.catalog;break;
      case 'toggle': {
        const i=local.indexOf(m.name);assert.notEqual(i,-1);
        local[i]=m.name.endsWith('.disabled')?m.name.slice(0,-9):m.name+'.disabled';break;
      }
      case 'remove': {const i=local.indexOf(m.name);assert.notEqual(i,-1);local.splice(i,1);break;}
      case 'enableBundled':case 'install':local.push(m.name);break;
      case 'import':local.push(m.folder==='mods'?'imported.jar':'imported.zip');break;
      default:throw Error('Unknown action '+m.action);
    }
    window.vesperReply(m.id,true,value);
  }};
  const file=name=>({filename:name,hashes:{sha512:'a'.repeat(128)},url:'https://cdn.modrinth.com/test',primary:true});
  const version=(id,p,deps=[])=>({id,project_id:p,version_type:'release',files:[file(p+'.jar')],dependencies:deps});
  const fetch=async url=>({ok:true,json:async()=>url.includes('/search?')?{hits:[{title:'Example',description:'Test',project_id:'project'}]}:url.includes('/project/project/')?[version('1','project',[{dependency_type:'required',project_id:'dependency',version_id:'2'}])]:[version('2','dependency')]});
  const app=new Function('document','window','fetch','clearTimeout','setTimeout','URLSearchParams',script+'\nreturn {refresh,action,install};')(document,window,fetch,()=>{},()=>0,URLSearchParams);
  await app.refresh();
  assert.equal(ids.palette.children.length,5);
  ids.themeChoice.selectedIndex=2;ids.themeChoice.onchange();await ids.saveColors.onclick();
  assert.equal(state.palette,'#101929,#1c2b45,#91b0ff,#edf3ff,#adc3e8');
  const row=name=>ids.items.children.find(a=>a.children[0]?.textContent===name);
  async function click(name,label) {
    const button=row(name)?.children.find(x=>x.textContent===label);assert.ok(button,'Missing '+name+' '+label);await button.onclick();
  }
  function check(value,name) {assert.ok(value,name+': '+ids.status.textContent);console.log('PASS: '+name);}
  await click('off.jar','Enable');check(state.mods.includes('off.jar'),'enable disabled mod');
  await click('base.jar','Disable');check(state.mods.includes('base.jar.disabled'),'disable mod');
  await click('base.jar','Remove');await click('base.jar','Confirm removal');check(!state.mods.includes('base.jar.disabled'),'confirmed mod removal');
  await click('addon','Enable');check(state.mods.includes('addon.jar')&&state.mods.includes('support.jar')&&state.mods.indexOf('support.jar')<state.mods.indexOf('addon.jar'),'bundled dependency enabled first');
  await ids.importFile.onclick();check(state.mods.includes('imported.jar'),'local mod import');
  await app.action(()=>app.install('project'));check(state.mods.includes('project.jar')&&state.mods.includes('dependency.jar')&&state.mods.indexOf('dependency.jar')<state.mods.indexOf('project.jar'),'Modrinth required dependency installed first');
  ids.kind.value='resourcepacks';await app.refresh();await click('texture.zip','Disable');check(state.resourcepacks.includes('texture.zip.disabled'),'resource pack toggle');
  await ids.importFile.onclick();check(state.resourcepacks.includes('imported.zip'),'resource pack import');
  ids.query.value='texture';await app.refresh();check(ids.items.children.length===1,'filter installed content');
  ids.query.value='';ids.modsTab.onclick();await app.refresh();check(ids.kind.value==='mods','Mods tab targets mods');
  ids.packsTab.onclick();await app.refresh();check(ids.kind.value==='resourcepacks','Resource packs tab targets resourcepacks');
}
test().catch(error=>{console.error(error);process.exitCode=1;});
