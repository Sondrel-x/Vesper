"""Run the Fabric demo in a virtual display, using an isolated game directory."""
import concurrent.futures,hashlib,json,os,shutil,subprocess,time
from pathlib import Path
home=Path('demo').absolute()
game=home/'.minecraft'
mods=game/'mods'
libs=home/'libs'
for d in (mods,libs,game/'assets/indexes'):d.mkdir(parents=True,exist_ok=True)
(game/'assets/indexes/test.json').write_text('{"objects":{}}')
downloads=[]
for file in ['resources/fabric.json',os.environ['RUNNER_TEMP']+'/wardrobe/game.json']:
    for lib in json.loads(Path(file).read_text())['libraries']:
        if 'natives-' in lib['name'] and not lib['name'].endswith('natives-linux'):continue
        a=lib['downloads']['artifact']
        downloads.append((a['url'],libs/Path(a['path']).name,'sha1',a['sha1']))
groups={'core','extra-render','threadtweak','oneclient','krypton','fast-ip-ping','c2me-fabric','reload','optional-performance','experimental','fadeless','maps','iris','terrain','voxy-extra','qol'}
rows=[r.split('\t') for r in Path('resources/catalog.tsv').read_text().splitlines()]
byid={r[2]:r for r in rows}
picked={r[2] for r in rows if r[0] in groups}
# Optimal FPS adds Nvidium on NVIDIA mesh-shader GPUs: it must load beside Sodium, Iris and Voxy and switch itself off here (no NVIDIA GPU).
picked.add('SfMw2IZN')
todo=list(picked)
while todo:
    row=byid.get(todo.pop())
    for dep in (row[6].split(',') if row and len(row)>6 and row[6] else []):
        if dep in byid and dep not in picked:picked.add(dep);todo.append(dep)
for r in rows:
    if r[2] in picked:downloads.append((r[5],mods/r[3],'sha512',r[4]))
def get(entry):
    url,dest,algorithm,digest=entry
    subprocess.run(['curl','--retry','3','-fsSL',url,'-o',dest],check=True)
    if hashlib.new(algorithm,dest.read_bytes()).hexdigest()!=digest:raise ValueError(dest)
with concurrent.futures.ThreadPoolExecutor(6) as pool:list(pool.map(get,downloads))
shutil.copy('resources/vesper-hud.jar',mods)
shutil.copy(os.environ['RUNNER_TEMP']+'/wardrobe/mc.jar',libs/'mc.jar')
subprocess.run(['java','-cp','stage/input/*:stage/tests','RenderTest',home],check=True)
# The Distant Terrain tuning writes these Voxy keys; check that Voxy keeps them.
voxy_keys={'section_render_distance':12,'service_threads':2,'sub_division_size':64}
(game/'config').mkdir(exist_ok=True)
(game/'config/voxy-config.json').write_text(json.dumps(voxy_keys))
marker=game/'vesper-render.starting'
marker.write_text('boot test')
with (home/'boot.log').open('w') as out:
    child=subprocess.Popen(['java','@launch.args','-Xmx4G','-Dvesper.render=on','-XX:ActiveProcessorCount=4','-Dvesper.adaptiveTerrain=2','-Dvesper.targetFps=30','-cp',str(libs)+'/*','net.fabricmc.loader.impl.launch.knot.KnotClient','--demo','--username','PreviewTest','--accessToken','0','--version','1.21.11','--gameDir','.', '--assetsDir','assets','--assetIndex','test'],cwd=game,stdout=out,stderr=subprocess.STDOUT)
    try:
        for _ in range(110):
            time.sleep(1)
            if child.poll() is not None:break
            log=(home/'boot.log').read_text(errors='replace')
            if 'Sound engine started' in log and 'textures/atlas/blocks' in log:
                time.sleep(12)
                if child.poll() is None:
                    print('Fabric survived renderer and atlas initialization with',len(list(mods.glob('*.jar'))),'JARs')
                    for line in log.splitlines():
                        low=line.lower()
                        if 'vesper' in low or 'nvidium' in low or 'loading' in low and 'mods' in low or 'mixin' in low and ('warn' in low or 'error' in low):print('  ',line[:240])
                    # Vesper Render milestone 1: the GPU check must run, report, and leave Sodium in charge on this software renderer.
                    report=json.loads((game/'vesper-render.json').read_text())
                    print('Vesper Render report:',json.dumps(report))
                    if report.get('milestone')!=1 or report.get('status')!='inactive' or 'llvmpipe' not in report.get('renderer',''):raise RuntimeError('Vesper Render GPU check did not run or did not fall back')
                    saved=json.loads((game/'config/voxy-config.json').read_text())
                    lost=[k for k,v in voxy_keys.items() if saved.get(k)!=v]
                    print('Voxy config after boot:',json.dumps(saved))
                    if len(saved)>len(voxy_keys) and lost:raise RuntimeError('Voxy rewrote its config without these tuned keys: '+', '.join(lost))
                    for _ in range(20):
                        if not marker.exists() or child.poll() is not None:break
                        time.sleep(1)
                    if marker.exists():raise RuntimeError('Vesper HUD did not clear vesper-render.starting after 300 frames')
                    if child.poll() is None:exit(0)
                break
        print((home/'boot.log').read_text(errors='replace')[-25000:])
        for report in (game/'crash-reports').glob('*.txt'):print(report.read_text(errors='replace')[:6500])
        raise RuntimeError('Demo startup failed')
    finally:
        if child.poll() is None:child.terminate()
