"""Makes the built-in pack's cloud noise: a 256x256 RGBA texture that tiles without seams, bound as noisetex.

    python tools/cloud-noise/make_cloud_noise.py OUT.png [--seed N]

Channels:
  R  smooth value-noise fbm, base cells 8 texels (32 to a tile), 4 octaves: the clouds' large shapes.
  G  the same at base cells 4 texels with another seed: finer detail, and the warp that makes soft clouds wispy.
  B  inverted cellular (Worley) noise, 16 cells to a tile, 1 at a cell's centre: for wearing cumulus edges.
  A  blue noise, a 64x64 tile repeated 4 times each way: the march's dither, read texel for texel. Blue noise has
     little coarse structure, so the march's steps break up into fine grain, not blotches.

    python tools/cloud-noise/make_cloud_noise.py --check

checks the A channel of shaders/textures/cloud_noise.png: it repeats every 64 texels, and it has less coarse
(low-frequency) power than white noise.

The same seed always gives the same picture. Needs Pillow and NumPy.
"""
import argparse
import math
import random

import numpy as np
from PIL import Image

SIZE = 256
BLUE = 64
PACK_NOISE = "src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/textures/cloud_noise.png"


def lattice(cells, rng):
    return [[rng.random() for _ in range(cells)] for _ in range(cells)]


def value_noise(grid, cells, x, y):
    """Smoothly interpolated value noise at texel (x, y); the lattice wraps, so the tile does too."""
    fx = x * cells / SIZE
    fy = y * cells / SIZE
    ix, iy = int(math.floor(fx)), int(math.floor(fy))
    tx, ty = fx - ix, fy - iy
    tx = tx * tx * (3 - 2 * tx)
    ty = ty * ty * (3 - 2 * ty)
    x0, x1 = ix % cells, (ix + 1) % cells
    y0, y1 = iy % cells, (iy + 1) % cells
    top = grid[y0][x0] + (grid[y0][x1] - grid[y0][x0]) * tx
    bottom = grid[y1][x0] + (grid[y1][x1] - grid[y1][x0]) * tx
    return top + (bottom - top) * ty


def fbm_channel(base_cells, octaves, rng):
    grids = [(base_cells << o, lattice(base_cells << o, rng)) for o in range(octaves)]
    out = []
    for y in range(SIZE):
        for x in range(SIZE):
            total, amplitude, norm = 0.0, 1.0, 0.0
            for cells, grid in grids:
                # Cells finer than a texel would only add aliasing; past 128 the lattice is texel-sized.
                total += value_noise(grid, min(cells, SIZE // 2), x + 0.5, y + 0.5) * amplitude
                norm += amplitude
                amplitude *= 0.5
            out.append(total / norm)
    return normalise(out)


def worley_channel(cells, rng):
    points = [[(rng.random(), rng.random()) for _ in range(cells)] for _ in range(cells)]
    size = SIZE / cells
    out = []
    for y in range(SIZE):
        for x in range(SIZE):
            cx, cy = (x + 0.5) / size, (y + 0.5) / size
            ix, iy = int(cx), int(cy)
            best = 9.0
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    px, py = points[(iy + dy) % cells][(ix + dx) % cells]
                    d = math.hypot(ix + dx + px - cx, iy + dy + py - cy)
                    best = min(best, d)
            out.append(1.0 - best)
    return normalise(out)


def blue_noise_tile(seed, sigma=1.5):
    """A BLUE x BLUE tile of blue noise in [0, 1), by void and cluster (Ulichney 1993) on a wrapping grid."""
    n = BLUE * BLUE
    d = np.minimum(np.arange(BLUE), BLUE - np.arange(BLUE))
    kernel = np.exp(-(d[:, None] ** 2 + d[None, :] ** 2) / (2.0 * sigma * sigma))

    def splat(energy, y, x, sign):
        energy += sign * np.roll(np.roll(kernel, y, axis=0), x, axis=1)

    def energy_of(pattern):
        return np.real(np.fft.ifft2(np.fft.fft2(pattern) * np.fft.fft2(kernel)))

    rng = np.random.default_rng(seed)
    pattern = np.zeros((BLUE, BLUE))
    pattern.flat[rng.choice(n, n // 10, replace=False)] = 1.0
    # Spread the starting dots evenly: move the tightest one into the largest gap until it is already there.
    energy = energy_of(pattern)
    while True:
        y, x = np.unravel_index(np.argmax(np.where(pattern == 1, energy, -np.inf)), pattern.shape)
        pattern[y, x] = 0.0
        splat(energy, y, x, -1)
        vy, vx = np.unravel_index(np.argmin(np.where(pattern == 0, energy, np.inf)), pattern.shape)
        pattern[vy, vx] = 1.0
        splat(energy, vy, vx, 1)
        if (vy, vx) == (y, x):
            break
    start = pattern.copy()
    ones = int(start.sum())
    rank = np.zeros((BLUE, BLUE), dtype=int)
    # Ranks below the start: take the tightest dot away each time.
    energy = energy_of(pattern)
    for r in range(ones - 1, -1, -1):
        y, x = np.unravel_index(np.argmax(np.where(pattern == 1, energy, -np.inf)), pattern.shape)
        pattern[y, x] = 0.0
        splat(energy, y, x, -1)
        rank[y, x] = r
    # Ranks above it: fill the largest gap each time.
    pattern = start
    energy = energy_of(pattern)
    for r in range(ones, n):
        y, x = np.unravel_index(np.argmin(np.where(pattern == 0, energy, np.inf)), pattern.shape)
        pattern[y, x] = 1.0
        splat(energy, y, x, 1)
        rank[y, x] = r
    return (rank + 0.5) / n


def coarse_power_share(tile):
    """The share of a tile's power (its mean taken away) at the lowest eighth of its frequencies."""
    spectrum = np.abs(np.fft.fft2(tile - tile.mean())) ** 2
    f = np.fft.fftfreq(tile.shape[0])
    radius = np.hypot(f[:, None], f[None, :])
    return spectrum[radius < 0.5 / 8].sum() / spectrum.sum()


def check(path):
    a = np.asarray(Image.open(path).convert("RGBA"), dtype=float)[:, :, 3] / 255.0
    tile = a[:BLUE, :BLUE]
    assert np.array_equal(a, np.tile(tile, (SIZE // BLUE, SIZE // BLUE))), "A must repeat every 64 texels"
    white = coarse_power_share(np.random.default_rng(1).random((BLUE, BLUE)))
    blue = coarse_power_share(tile)
    assert blue < 0.25 * white, f"A's coarse power {blue:.4f} should be well below white noise's {white:.4f}"
    print(f"ok: A repeats every {BLUE} texels; coarse power {blue:.4f} against white noise {white:.4f}")


def normalise(values):
    lo, hi = min(values), max(values)
    return [(v - lo) / (hi - lo) for v in values]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", nargs="?", default=PACK_NOISE)
    parser.add_argument("--seed", type=int, default=2026)
    parser.add_argument("--check", action="store_true", help="check the A channel of OUT instead of writing it")
    args = parser.parse_args()
    if args.check:
        check(args.out)
        return
    rng = random.Random(args.seed)
    r = fbm_channel(32, 4, rng)  # 8-texel cells
    g = fbm_channel(64, 4, rng)  # 4-texel cells
    b = worley_channel(16, rng)
    a = np.tile(blue_noise_tile(args.seed), (SIZE // BLUE, SIZE // BLUE)).flatten().tolist()
    image = Image.new("RGBA", (SIZE, SIZE))
    image.putdata([tuple(round(c * 255) for c in px) for px in zip(r, g, b, a)])
    image.save(args.out)


if __name__ == "__main__":
    main()
