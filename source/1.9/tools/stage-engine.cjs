// Stage only HUD sources and resources. interop-scan is never packaged.
const fs=require('node:fs'), path=require('node:path'), out=process.argv[2]
for(const dir of ['src','resources'])
  fs.cpSync(path.join(__dirname,'../hud',dir),path.join(out,dir),{recursive:true})
if(process.env.VESPER_PRIVATE_SODIUM_BRIDGE==='1') process.exit(0)
const root=path.join(out,'src/vesper/engine')
for(const dir of ['bridge','mixin/sodiumbridge']){
  for(const file of fs.readdirSync(path.join(root,dir)))
    if(dir!=='bridge'||file.startsWith('Sodium')) fs.unlinkSync(path.join(root,dir,file))
}
const config=path.join(out,'resources/vesper-engine.mixins.json')
const json=JSON.parse(fs.readFileSync(config,'utf8'))
for(const list of ['client','mixins']) if(json[list])
  json[list]=json[list].filter(name=>!name.startsWith('sodiumbridge.'))
fs.writeFileSync(config,JSON.stringify(json))
function change(file,pattern,replacement){
  const p=path.join(root,file+'.java'), src=fs.readFileSync(p,'utf8')
  const result=src.replace(pattern,replacement)
  if(result===src) throw Error('Update licence filter for '+file)
  fs.writeFileSync(p,result)
}
for(const file of ['EngineCheck','EngineMixinPlugin','EngineReport'])
  change(file,/^.*SodiumBridge.*$/gm,'')
change('BackendPlan','vesper.engine.bridge.SodiumBridge.ID','"sodiumbridge"')
change('Modules','public static State state(Module m){',
  '$&\n        if(m.id().equals(BackendPlan.BRIDGE))return new State(false,"excluded from build");')
change('VkTerrain',/^.*(?:import .*SodiumBridge|SodiumBridge.armFrame).*$/gm,'')
change('VkTerrain',/SodiumBridge\.enabled\(\)/g,'false')
change('VkTerrain','SodiumBridge.ID','BackendPlan.BRIDGE')
