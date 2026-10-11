"""Writes the two textures of the deferred test pack. Run from this folder: python make-textures.py"""
import os
import struct
import zlib


def png(path, size, pixel):
    rows = b''.join(b'\x00' + b''.join(bytes(pixel(x, y)) for x in range(size)) for y in range(size))

    def chunk(kind, data):
        body = kind + data
        return struct.pack('>I', len(data)) + body + struct.pack('>I', zlib.crc32(body) & 0xFFFFFFFF)

    header = struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as f:
        f.write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))


def noise(x, y):
    # A fixed hash: the same file every time.
    v = (x * 73856093 ^ y * 19349663 ^ (x * y) * 83492791) & 0xFF
    return (v, (v * 7) & 0xFF, (v * 13) & 0xFF, 255)


def stripes(x, y):
    return (255, 200, 0, 255) if (x // 4) % 2 == 0 else (0, 60, 255, 255)


png('shaders/tex/noise.png', 16, noise)
png('shaders/tex/stripes.png', 16, stripes)
