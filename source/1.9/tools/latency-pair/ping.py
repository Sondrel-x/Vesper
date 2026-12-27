"""Run while connected. No application data sent. Does not edit Minecraft settings."""
import argparse,datetime,ipaddress,json,socket,statistics,time,hashlib
from pathlib import Path
def connect(ip,port):
    t=time.perf_counter_ns()
    with socket.socket(socket.AF_INET6 if ip.version==6 else socket.AF_INET,socket.SOCK_STREAM) as sock:
        sock.settimeout(2)
        sock.connect((str(ip),port))
        return round((time.perf_counter_ns()-t)/1e6,3)
def summary(rows):
    pairs=[(r['hud'],r['tcp']) for r in rows if r['tcp'] is not None]
    result={'paired':len(pairs),'failed':len(rows)-len(pairs)}
    if pairs:
        result.update(hudMedianMs=statistics.median(a for a,b in pairs),
                      tcpMedianMs=statistics.median(b for a,b in pairs),
                      medianGapMs=statistics.median(a-b for a,b in pairs))
    return result
def main():
    p=argparse.ArgumentParser()
    p.add_argument('label',choices=['control','before','after'])
    p.add_argument('ip',type=ipaddress.ip_address)
    p.add_argument('port',type=int)
    p.add_argument('output',type=Path)
    p.add_argument('--source',choices=['player','server-list'],required=True)
    p.add_argument('--game',type=Path)
    p.add_argument('--compare',type=Path)
    a=p.parse_args()
    if not 1<=a.port<=65535 or a.output.exists(): p.error('Check port or use a new output file')
    endpoint=hashlib.sha256(f'{a.ip}|{a.port}'.encode()).hexdigest()[:16]
    old=json.loads(a.compare.read_text()) if a.compare else None
    if old and old['endpoint']!=endpoint:p.error('Different IP or port')
    if old and old.get('source')!=a.source:p.error('Different measurement source')
    if a.source=='server-list' and a.game:p.error('Measure game queue only in player mode')
    rows=[]
    start=time.time()
    for i in range(6):
        if i:time.sleep(15)
        while True:
            value=input(f'{i+1}/6 Current {a.source} ping in ms > ').strip()
            if value.isdecimal() and len(value)<=6: break
        stamp=datetime.datetime.now(datetime.timezone.utc).isoformat()
        try: ms=connect(a.ip,a.port)
        except OSError: ms=None
        rows.append(dict(time=stamp,hud=int(value),tcp=ms))
        print('TCP connect ms',ms)
    report=dict(endpoint=endpoint,source=a.source,label=a.label,samples=rows,summary=summary(rows))
    if a.game:
        input('Quit Minecraft normally, then press Enter > ')
        path=a.game/'vesper-engine.json'
        if path.is_file() and path.stat().st_mtime>=start:
            probe=json.loads(path.read_text(encoding='utf-8'))['modules'].get('latencyprobe',{})
            report['session']={k:probe[k] for k in ['state','nettyToMain','packetQueueWait','inputToEligibleSubmit'] if k in probe}
        if not report.get('session',{}).get('packetQueueWait',{}).get('samples'):
            print('No fresh packet timings. Treat as unmeasured.')
    with a.output.open('x') as f:json.dump(report,f,indent=2)
    print(report['summary'])
    if old:
        prior=summary(old['samples'])
        if min(prior['paired'],report['summary']['paired'])<5: print('Too few paired readings')
        else: print('Median gap change in ms',report['summary']['medianGapMs']-prior['medianGapMs'])
if __name__=='__main__':main()
