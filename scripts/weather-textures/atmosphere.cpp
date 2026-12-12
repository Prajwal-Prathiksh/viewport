// Offline optical effects and periodic, warped fractal clouds for the TV compositor.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <random>
using namespace std;
constexpr int W = 1920, H = 1080;
mt19937 rng(12309);
double rand1() { return rng() / 4294967296.; }
double lut[512][512], stars[H][W];
double sat(double x) { return clamp(x, 0., 1.); }
double smooth(double x) {
    x = sat(x);
    return x * x * (3 - 2 * x);
}
double gauss(double x) { return exp(-x * x); }
double blend(double a, double b, double t) { return a + (b - a) * t; }
struct Color {
    double r, g, b;
    Color operator+(Color c) const { return {r + c.r, g + c.g, b + c.b}; }
    Color operator*(double t) const { return {r * t, g * t, b * t}; }
};
Color mix(Color a, Color b, double t) { return a * (1 - t) + b * t; }
struct Image {
    FILE* file;
    Image(const char* name) : file(fopen(name, "wb")) { fprintf(file, "P6\n%d %d\n255\n", W, H); }
    void pixel(Color c) {
        double d = (rand1() + rand1() - 1) * 1.8;
        for (double x : {c.r, c.g, c.b}) fputc(clamp(int(x + d + .5), 0, 255), file);
    }
};
// Wrapping each octave independently keeps moving layers seamless.
double noise(double x, double y, int period) {
    int i = floor(x), j = floor(y);
    auto n = [&](int a, int b) { return lut[b & 511][a & (period - 1)]; };
    double u = smooth(x - i), v = smooth(y - j);
    return blend(blend(n(i, j), n(i + 1, j), u), blend(n(i, j + 1), n(i + 1, j + 1), u), v);
}
double fractal(double x, double y, int p, int count) {
    double a = .57, sum = 0;
    for (int i = 0; i < count; i++, p *= 2, a *= .56, x = x * 2 + 17, y = y * 2 + 7) sum += a * noise(x, y, p);
    return sum;
}
// Fine filaments curl along a larger shear field. The two channels travel at separate speeds.
Color cloud(double u, double v) {
    double x = u * 4, y = v * 6;
    double s = fractal(x, y, 4, 5), t = fractal(x + 2, y + 18, 4, 5);
    double a = fractal(x * 2 + s, y * 2 + t * 1.35 + sin(x * 3.14159) * .45, 8, 7);
    double b = fractal(x + s * .7, y * 1.32 + s + t * .6 + 12, 4, 8);
    return {255 * smooth((a + s * .35 + .17) * 1.19), 255 * smooth((b + t * .3 + .18) * 1.27), 0};
}
Color solar(double x, double y) {
    double dx = x - 802, dy = y - 221, r = hypot(dx, dy), angle = atan2(dy, dx);
    Color sky = mix({23, 85, 161}, {111, 182, 233}, smooth((y + 95) / 980));
    sky = sky + Color{30, 21, 8} * gauss((x - 930) / 620);
    double beams = pow(abs(cos(angle * 4 + .25)), 38) * .075 + pow(abs(cos(angle * 7)), 70) * .027;
    double light = .34 * gauss(r / 435) + .35 * gauss(r / 176) + .36 * gauss(r / 86) + beams * gauss(r / 290);
    sky = mix(sky, {255, 246, 235}, sat(light));
    sky = sky + Color{8, 14, 7} * gauss((r - 243) / 25) + Color{8, 2, 7} * gauss((r - 226) / 21);
    sky = mix(sky, {255, 255, 252}, smooth((68 - r) / 25));
    for (auto g : {Color{147, 13, .12}, Color{178, 23, .075}, Color{309, 31, .085}, Color{418, 49, .055}}) {
        double q = hypot(dx - .43 * g.r, dy - g.r) / g.g;
        sky = mix(sky, {210, 250, 255}, g.b * (smooth((1.12 - q) * 4) + .5 * gauss((q - .94) / .095)));
    }
    return sky;
}
int main() {
    for (auto& row : lut)
        for (double& n : row) n = rand1() * 2 - 1;
    for (int i = 0; i < 2150; i++) {
        int x = 10 + rand1() * (W - 20), y = 10 + rand1() * (H - 20);
        double l = pow(rand1(), 4), sigma = .48 + l * .74;
        for (int j = -9; j <= 9; j++)
            for (int k = -9; k <= 9; k++) {
                double d = hypot(j, k);
                stars[y + j][x + k] += (42 + 200 * l) * (gauss(d / sigma) + .125 * l * gauss(d / 4));
            }
    }
    Image day("day.ppm"), night("night.ppm"), mask("cloud.ppm");
    for (int y = 0; y < H; y++)
        for (int x = 0; x < W; x++) {
            double u = x / double(W), v = y / double(H);
            Color m = cloud(u, v), d = solar(x, y);
            Color n = mix({6, 10, 34}, {52, 60, 106}, smooth(v + .06)) +
                      Color{20, 26, 43} * gauss(hypot(x - 840, y - 395) / 415) +
                      Color{.91, .95, 1} * stars[y][x];
            day.pixel(d);
            night.pixel(n);
            mask.pixel(m);
        }
}
