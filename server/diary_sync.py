"""One private diary per pairing key. Photos and local credentials never enter the protocol."""
from contextlib import closing
from datetime import date
import hashlib
import hmac
import json
import math
from pathlib import Path
import re
import secrets
import sqlite3

LIMIT = 4_000_000


def validate(item):
    if not isinstance(item, dict) or not re.fullmatch('[a-f0-9]{32}', str(item.get('uid', ''))):
        raise ValueError()
    if type(item['version']) is not int or not 1 <= item['version'] < 2**53:
        raise ValueError()
    if type(item['deleted']) is not bool:
        raise ValueError()
    fields = {'uid', 'version', 'deleted'}
    if not item['deleted']:
        fields.update(['name', 'day', 'grams', 'kcal', 'protein', 'fat', 'carbs'])
        if not isinstance(item['name'], str) or not 1 <= len(item['name'].strip()) <= 140:
            raise ValueError()
        if date.fromisoformat(item['day']).isoformat() != item['day']:
            raise ValueError()
        for key in ('grams', 'kcal', 'protein', 'fat', 'carbs'):
            v = item[key]
            if type(v) not in (int, float) or not math.isfinite(v) or v < 0:
                raise ValueError()
        if not 0 < item['grams'] <= 100000:
            raise ValueError()
    if set(item) != fields:
        raise ValueError()


class Diary:
    def __init__(self, directory):
        root = Path(directory)
        root.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.key = root / 'pairing.txt'
        if not self.key.exists():
            with self.key.open('x') as out:
                out.write(secrets.token_hex(16) + '\n')
        secret = self.key.read_text().strip()
        if not re.fullmatch('[a-f0-9]{32}', secret):
            raise ValueError("Invalid pairing key")
        self.authorization = 'Bearer ' + secret
        self.db = root / (hashlib.sha256(secret.encode()).hexdigest() + '.sqlite')
        with closing(sqlite3.connect(self.db)) as db:
            db.execute("CREATE TABLE IF NOT EXISTS meals(uid TEXT PRIMARY KEY, version INTEGER, data TEXT)")

    def exchange(self, changes):
        if not isinstance(changes, list):
            raise ValueError()
        for item in changes:
            validate(item)
        with closing(sqlite3.connect(self.db)) as db, db:
            db.execute("BEGIN IMMEDIATE")
            for item in changes:
                db.execute("""INSERT INTO meals VALUES(?,?,?) ON CONFLICT(uid) DO UPDATE SET
                    version=excluded.version, data=excluded.data WHERE excluded.version>meals.version""",
                           (item['uid'], item['version'], json.dumps(item, ensure_ascii=False)))
            entries = [json.loads(row[0]) for row in db.execute("SELECT data FROM meals ORDER BY uid")]
            if len(json.dumps(entries, ensure_ascii=False).encode()) > LIMIT - 1024:
                raise OverflowError()
            return entries

    def handle(self, request):
        if not hmac.compare_digest(request.headers.get('Authorization','').encode(), self.authorization.encode()):
            request.respond(401, {'error': 'invalid key'})
            return
        try:
            length = int(request.headers.get('Content-Length', 0))
            if not 0 < length <= LIMIT:
                raise OverflowError()
            body = json.loads(request.rfile.read(length))
            rows = self.exchange(body['changes'])
            request.respond(200, {'entries': rows})
        except (ValueError, KeyError, TypeError, RecursionError):
            request.respond(400, {'error': 'invalid entry'})
        except OverflowError:
            request.respond(413, {'error': 'size limit'})
        except sqlite3.Error:
            request.respond(503, {'error': 'storage unavailable'})
