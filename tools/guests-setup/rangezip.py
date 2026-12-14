"""A zip file that is read by HTTP range requests (or from a local file): only the end of the file is fetched, which holds the
central directory. The generators use it for "the IPSW's own zip directory"; nothing of an IPSW's content is downloaded.

  python3 -I -B rangezip.py SOURCE [NAME...]    list the entries (name, size, stored size, method, CRC-32), or only the named ones
"""
import io
import sys
import urllib.request
import zipfile


class RangeFile(io.RawIOBase):
    """Seekable, read-only view of a URL (Accept-Ranges: bytes). Every read is a range request; a read of the last 4 MiB is cached."""

    def __init__(self, url):
        self.url = url
        req = urllib.request.Request(url, method='HEAD')
        with urllib.request.urlopen(req, timeout=60) as r:
            self.size = int(r.headers['Content-Length'])
            self.digest = r.headers.get('x-amz-meta-digest-sha256')
            if r.headers.get('Accept-Ranges') != 'bytes':
                raise OSError(f'{url}: the server does not take range requests')
        self.pos = 0
        self.tail = None
        self.requests = 0
        self.bytes = 0

    def readable(self):
        return True

    def seekable(self):
        return True

    def tell(self):
        return self.pos

    def seek(self, off, whence=0):
        self.pos = off if whence == 0 else self.pos + off if whence == 1 else self.size + off
        return self.pos

    def _range(self, a, b):
        req = urllib.request.Request(self.url, headers={'Range': f'bytes={a}-{b - 1}'})
        with urllib.request.urlopen(req, timeout=120) as r:
            data = r.read()
        self.requests += 1
        self.bytes += len(data)
        if len(data) != b - a:
            raise OSError(f'{self.url}: asked for {b - a} bytes at {a}, got {len(data)}')
        return data

    def read(self, n=-1):
        if n < 0 or self.pos + n > self.size:
            n = self.size - self.pos
        if n <= 0:
            return b''
        if self.tail is None or self.pos < self.tail[0]:
            if self.pos + n > self.size - (4 << 20) and n < (4 << 20):
                a = max(0, self.size - (4 << 20))
                self.tail = (a, self._range(a, self.size))
        if self.tail is not None and self.pos >= self.tail[0]:
            a = self.pos - self.tail[0]
            data = self.tail[1][a:a + n]
        else:
            data = self._range(self.pos, self.pos + n)
        self.pos += len(data)
        return data

    def readinto(self, b):
        data = self.read(len(b))
        b[:len(data)] = data
        return len(data)


def open_zip(source):
    """(ZipFile, file object, size, the server's SHA-256 of the whole file or None)."""
    if source.startswith(('http://', 'https://')):
        f = RangeFile(source)
        return zipfile.ZipFile(f), f, f.size, f.digest
    f = open(source, 'rb')
    f.seek(0, 2)
    size = f.tell()
    f.seek(0)
    return zipfile.ZipFile(f), f, size, None


if __name__ == '__main__':
    z, f, size, digest = open_zip(sys.argv[1])
    want = set(sys.argv[2:])
    print(f'{sys.argv[1]}: {size} bytes, sha256 {digest}, {len(z.infolist())} entries')
    for i in z.infolist():
        if not want or i.filename in want:
            print(f'{i.filename}\t{i.file_size}\t{i.compress_size}\tmethod {i.compress_type}\tcrc {i.CRC:08x}')
    if hasattr(f, 'requests'):
        print(f'{f.requests} requests, {f.bytes} bytes fetched')
