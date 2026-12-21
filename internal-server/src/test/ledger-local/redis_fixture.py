"""Start only a disposable loopback Redis, never a supplied development URL."""
from contextlib import contextmanager
import os
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import time

import redis
from redis.backoff import NoBackoff
from redis.retry import Retry


class RedisFixture:
    def __init__(self, executable, directory):
        with socket.socket() as reserved:
            reserved.bind(('127.0.0.1', 0))
            self.port = reserved.getsockname()[1]
        password = secrets.token_urlsafe(32)
        self.url = f'redis://:{password}@127.0.0.1:{self.port}/0'
        self.client = redis.Redis(host='127.0.0.1', port=self.port, password=password,
                                  decode_responses=True, socket_connect_timeout=.5, socket_timeout=3,
                                  retry=Retry(NoBackoff(), 0))
        settings = directory / 'isolated.conf'
        settings.write_text(f'bind 127.0.0.1\nport {self.port}\nprotected-mode yes\n'
                            f'requirepass {password}\nsave ""\nappendonly no\nmaxclients 128\nloglevel warning\n', encoding='ascii')
        self.log = (directory / 'redis.log').open('wb')
        self.process = subprocess.Popen([str(executable), settings.name], cwd=directory,
            stdout=self.log, stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
        try:
            for _ in range(100):
                if self.process.poll() is not None:
                    details = (directory / 'redis.log').read_text('utf8', errors='replace')[-1500:]
                    raise RuntimeError('Disposable Redis exited before startup: ' + details.replace(password, '***'))
                try:
                    if self.client.ping():
                        return
                except redis.RedisError:
                    time.sleep(.1)
            raise RuntimeError('Disposable Redis startup timed out')
        except BaseException:
            self.stop()
            raise

    def stop(self):
        if self.process.poll() is None:
            try:
                self.client.shutdown(nosave=True)
            except redis.RedisError:
                pass
            try:
                self.process.wait(timeout=8)
            except subprocess.TimeoutExpired:
                self.process.terminate()
                self.process.wait(timeout=8)
        self.client.close()
        self.log.close()


@contextmanager
def isolated_redis():
    value = os.environ.get('FINK_TEST_REDIS_SERVER')
    if not value or not Path(value).is_file():
        raise RuntimeError('Set FINK_TEST_REDIS_SERVER to a local redis-server executable; queue tests were not run')
    with tempfile.TemporaryDirectory(prefix='fink-redis-isolated-') as directory:
        fixture = RedisFixture(Path(value).resolve(), Path(directory))
        try:
            yield fixture
        finally:
            fixture.stop()
