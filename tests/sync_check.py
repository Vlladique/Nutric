"""Loopback HTTP test. Pass --android to include the installed instrumentation APK."""
from pathlib import Path
import sys
import tempfile
import threading
import subprocess
import json
from urllib.request import Request, urlopen
from urllib.error import HTTPError

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"server"))
from server import Handler, ThreadingHTTPServer
from diary_sync import Diary


def send(changes, key):
    req=Request(base+'/sync',data=json.dumps({'changes':changes}).encode(),
                headers={'Authorization':'Bearer '+key,'Content-Type':'application/json'})
    try:
        with urlopen(req, timeout=5) as response:
            return response.status, json.load(response)['entries']
    except HTTPError as error:
        return error.code, None


android='--android' in sys.argv
with tempfile.TemporaryDirectory() as root, ThreadingHTTPServer(('127.0.0.1',18203 if android else 0), Handler) as httpd:
    httpd.diary=Diary(root)
    key=httpd.diary.key.read_text().strip()
    base=f'http://127.0.0.1:{httpd.server_port}'
    thread=threading.Thread(target=httpd.serve_forever)
    thread.start()
    try:
        assert send([], 'wrong')[0]==401
        if android:
            result=subprocess.check_output(['adb','shell','am','instrument','-w','-e','key',key,
                'ru.chumakov.nutric.test/ru.chumakov.nutric.NutricChecks'],text=True,timeout=60)
            print(result)
            assert 'PASS' in result and 'bidirectional' in result
        meal=dict(uid='a'*32,version=1,deleted=False,day='2026-01-02',name='Рис',
                  grams=100,kcal=130,protein=3,fat=0.3,carbs=28)
        assert send([dict(meal,grams=-1)],key)[0]==400
        assert send([dict(meal,photo='bad')],key)[0]==400
        assert meal in send([meal,meal],key)[1]
        updated=dict(meal,version=2,grams=120)
        assert updated in send([updated],key)[1]
        assert updated in send([meal],key)[1]
        removed=dict(uid=meal['uid'],version=3,deleted=True)
        assert removed in send([removed],key)[1]
        assert removed in send([updated],key)[1]
        assert not any(row.get('name') for row in send([],key)[1])
        print('PASS HTTP validation, authentication, retries, updates and deletion')
    finally:
        httpd.shutdown()
        thread.join()
