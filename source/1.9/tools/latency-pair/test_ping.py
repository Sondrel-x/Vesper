from ping import *
import threading
with socket.socket() as s:
    s.bind(('127.0.0.1',0));s.listen()
    t=threading.Thread(target=lambda:s.accept()[0].close());t.start()
    assert connect(ipaddress.ip_address('127.0.0.1'),s.getsockname()[1])>=0
    t.join()
assert summary([dict(hud=300,tcp=50),dict(hud=100,tcp=None)])['medianGapMs']==250
assert 'medianGapMs' not in summary([dict(hud=50,tcp=None)])
print('loopback, paired comparison and missing TCP test passed')
