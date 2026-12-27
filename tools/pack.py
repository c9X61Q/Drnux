"""Pack a local, signed-package Alpine tree into the APK's offline asset."""
from pathlib import Path
import gzip, struct, sys, os, shutil

root = Path(sys.argv[1])
for sub in ['root/.config', 'usr/local/bin', 'run/drnux', 'tmp', 'proc', 'dev']:
    (root/sub).mkdir(exist_ok=True, parents=True)
shutil.copyfile('guest/weston.ini', root/'root/.config/weston.ini')
shutil.copyfile('guest/drnux-desktop', root/'usr/local/bin/drnux-desktop')
(root/'usr/local/bin/drnux-desktop').chmod(0o755)
for exe in ['weston', 'weston-simple-touch', 'weston-terminal', 'wev']:
    assert (root/'usr/bin'/exe).is_file()
paths = sorted(root.rglob('*'), key=lambda p: (p.is_symlink(), str(p)))
def field(s):
    data = s.encode()
    return struct.pack('>H', len(data)) + data
with gzip.GzipFile('app/src/main/assets/alpine.drx', 'wb', compresslevel=5, mtime=0) as f:
    f.write(b'DRX1'+struct.pack('>I',len(paths)))
    for path in paths:
        f.write(field(str(path.relative_to(root))))
        if path.is_symlink():
            f.write(b'L'+field(os.readlink(path)))
        elif path.is_dir():
            f.write(b'D')
        else:
            assert path.is_file(), path
            f.write((b'X' if path.stat().st_mode & 0o111 else b'F')+struct.pack('>I',path.stat().st_size))
            with path.open('rb') as src:
                shutil.copyfileobj(src, f)
print(len(paths), 'entries')
