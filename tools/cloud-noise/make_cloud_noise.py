"""Makes the built-in pack's cloud noise: a 256x256 RGBA texture that tiles without seams, bound as noisetex.

    python tools/cloud-noise/make_cloud_noise.py OUT.png [--seed N]

Channels:
  R  smooth value-noise fbm, base cells 8 texels (32 to a tile), 4 octaves: the clouds' large shapes.
  G  the same at base cells 4 texels with another seed: finer detail, and the warp that makes soft clouds wispy.
  B  inverted cellular (Worley) noise, 16 cells to a tile, 1 at a cell's centre: for wearing cumulus edges.
  A  white noise: a per-texel dither.

The same seed always gives the same picture. Needs Pillow.
"""
import argparse
import math
import random

from PIL import Image

SIZE = 256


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


def normalise(values):
    lo, hi = min(values), max(values)
    return [(v - lo) / (hi - lo) for v in values]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out")
    parser.add_argument("--seed", type=int, default=2026)
    args = parser.parse_args()
    rng = random.Random(args.seed)
    r = fbm_channel(32, 4, rng)  # 8-texel cells
    g = fbm_channel(64, 4, rng)  # 4-texel cells
    b = worley_channel(16, rng)
    a = [rng.random() for _ in range(SIZE * SIZE)]
    image = Image.new("RGBA", (SIZE, SIZE))
    image.putdata([tuple(round(c * 255) for c in px) for px in zip(r, g, b, a)])
    image.save(args.out)


if __name__ == "__main__":
    main()
