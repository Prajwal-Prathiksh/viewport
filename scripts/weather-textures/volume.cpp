// Offline periodic cloud volume. Red stores optical coverage, green stores scattered sunlight.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <random>
#include <vector>
using namespace std;
constexpr int W = 1536, H = 864, D = 96;
float table[64][64][64];
float sat(float x) { return max(0.f, min(x, 1.f)); }
float curve(float x) { return x * x * (3 - 2 * x); }
float mixf(float a, float b, float t) { return a + t * (b - a); }
// Wrap the horizontal noise lattice at each octave, including the warp.
float noise(float x, float y, float z, int n) {
    int i = floor(x), j = floor(y), k = floor(z);
    float a = curve(x - i), b = curve(y - j), c = curve(z - k);
    int x0 = (i & (n - 1)) & 63, x1 = ((i + 1) & (n - 1)) & 63;
    auto row = [&](int r, int s) {
        float* p = table[s & 63][r & 63];
        return mixf(p[x0], p[x1], a);
    };
    return mixf(mixf(row(j, k), row(j + 1, k), b), mixf(row(j, k + 1), row(j + 1, k + 1), b), c);
}
// Broad cells set the silhouette. Ridged detail bites into the boundary at decreasing scales.
float field(float x, float y, float z) {
    float wx = noise(x + 13, y, z + 9, 4), wy = noise(x, y + 17, z, 4);
    float v = .62f * noise(x, y, z, 4) + .34f * noise(x * 2, y * 2, z * 2, 8);
    x += .23f * wx;
    y += .22f * wy;
    float amp = .43f;
    for (int i = 0; i < 6; i++) {
        x = x * 2 + 17;
        y = y * 2 + 9;
        z = z * 2 + 7;
        float r = noise(x + .37f * y + .23f * z, y * .86f + z * .51f, z * .86f - y * .51f, 8 << i);
        v += amp * (.36f - abs(r));
        amp *= .59f;
    }
    return v;
}
vector<float> density(W * H * D);
unsigned char rgb[H][W][3];
// A mass of overlapping lobes gives cumulus a flat base and rising towers.
void lobe(int cx, int cy, int cz, float radius) {
    for (int z = max(0, cz - int((radius + 62) / 4)); z <= min(D - 1, cz + int((radius + 62) / 4)); z++)
        for (int y = max(0, cy - int((radius + 62))); y < min(H, cy + int((radius + 62))); y++)
            for (int x = cx - int((radius + 62)); x < cx + (radius + 62); x++) {
                float dx = x - cx, dy = (y - cy) * 1.14f, dz = (z - cz) * 4.f;
                float& cell = density[(z * H + y) * W + (x + W) % W];
                cell = max(cell, radius + 62.f - sqrtf(dx * dx + dy * dy + dz * dz));
            }
}
int main() {
    mt19937 gen(2307);
    for (auto& a : table)
        for (auto& b : a)
            for (auto& v : b) v = 2.f * gen() / 4294967296.f - 1;
    auto rnd = [&]() { return gen() / 4294967296.f; };
    for (int i = 0; i < 12; i++) {
        int cx = int(rnd() * W), cy = i % 3 * 325 + 110 + int(rnd() * 145);
        for (int j = -4; j <= 4; j++) {
            float r = 42 + 116 * rnd() * (1 - abs(j) * .16f);
            int x = cx + j * 52, y = cy - r * .46f, z = 40 + int(rnd() * 18);
            lobe(x, y, z, r);
            for (int k = 0; k < 13; k++) {
                float angle = rnd() * 6.283f;
                lobe(x + .86f * r * cosf(angle), y + .76f * r * sinf(angle), z + int(rnd() * 24) - 12,
                     r * (.15f + .28f * rnd()));
            }
        }
    }
#pragma omp parallel for schedule(dynamic)
    for (int z = 0; z < D; z++)
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                float& cell = density[(z * H + y) * W + x];
                if (cell <= 0) continue;
                float v = field(x / 192.f, 8 + y / 186.f, 15 + z / 46.f);
                cell = curve(sat((cell - 66.f + v * 70.f) / 24.f));
            }
// March toward a high, slightly backlit sun. A wide penumbra simulates multiple scattering.
#pragma omp parallel for schedule(dynamic)
    for (int y = 0; y < H; y++)
        for (int x = 0; x < W; x++) {
            float trans = 1, lit = 0;
            for (int z = 0; z < D && trans > .002f; z++) {
                float d = density[(z * H + y) * W + x];
                if (d < .001f) continue;
                float tau = 0;
                for (int s = 1; s <= 42 && y >= 3 * s && z >= s / 3; s++) {
                    int q = ((z - s / 3) * H + y - 3 * s) * W + (x + s) % W;
                    tau += density[q];
                }
                float direct = expf(-.23f * tau), bounce = expf(-.048f * tau);
                float alpha = d * .145f;
                lit += trans * alpha * (.53f * direct + .47f * bounce);
                trans *= 1 - alpha;
            }
            float a = 1 - trans, l = lit / max(.0001f, a);
            rgb[y][x][0] = 255 * a;
            rgb[y][x][1] = 255 * l;
        }
    FILE* f = fopen("volume.ppm", "wb");
    fprintf(f, "P6\n%d %d\n255\n", W, H);
    fwrite(rgb, 1, sizeof rgb, f);
    fclose(f);
}
