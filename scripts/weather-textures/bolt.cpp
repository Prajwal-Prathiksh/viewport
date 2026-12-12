// Bake four branching channels with narrow cores and broad optical scatter.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <random>
using namespace std;
constexpr int W = 768, H = 768;
float atlas[H * 2][W * 2];
mt19937 rng(3493);
double u() { return rng() / 4294967296.; }
int ox, oy;
// Distance to the segment keeps the glow continuous through sharp bends.
void stroke(double x, double y, double a, double b, double strength) {
    double dx = a - x, dy = b - y;
    for (int j = max(0, int(min(y, b)) - 24); j < min(H, int(max(y, b)) + 25); j++)
        for (int i = max(0, int(min(x, a)) - 24); i < min(W, int(max(x, a)) + 25); i++) {
            double k = clamp(((i - x) * dx + (j - y) * dy) / (dx * dx + dy * dy + .0001), 0., 1.);
            double d = hypot(i - x - dx * k, j - y - dy * k);
            double e = strength *
                       (1.6 * exp(-d * d / (.5 + strength * 2)) + .58 * exp(-d * .29) + .19 * exp(-d * .09));
            float& p = atlas[j + oy][i + ox];
            p = max(p, float(e));
        }
}
// Recursive midpoint displacement changes direction at several scales.
void channel(double x, double y, double a, double b, double power, int depth, int order) {
    if (depth == 0) {
        stroke(x, y, a, b, power);
        return;
    }
    double len = hypot(a - x, b - y);
    double m = (a + x) / 2 + len * (u() - .5) * .46, n = (b + y) / 2 + len * (u() - .5) * .26;
    if (order < 2 && depth >= 4 && depth <= 6 && u() < .48) {
        double sign = u() < .5 ? -1 : 1;
        channel(m, n, m + sign * len * (.5 + u()), n + len * (u() + .05), power * .57, depth - 1, order + 1);
    }
    channel(x, y, m, n, power, depth - 1, order);
    channel(m, n, a, b, power * (order == 0 ? .999 : .965), depth - 1, order);
}
int main() {
    for (int i = 0; i < 4; i++) {
        ox = i % 2 * W;
        oy = i / 2 * H;
        channel(384, 28, 300 + 180 * u(), 750, 1, 8, 0);
    }
    printf("P5\n%d %d\n255\n", 2 * W, 2 * H);
    for (int y = 0; y < H * 2; y++)
        for (int x = 0; x < W * 2; x++) {
            double fade = min({1., (x % W) / 40., (W - x % W) / 40., (y % H) / 95., (H - y % H) / 145.});
            putchar(int(255 * min(1., atlas[y][x] * fade)));
        }
}
