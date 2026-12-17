// Assemble only public assets. Usage: node scripts/build_site.mjs scratch/YYYY-MM-DD-pages/site
import { cpSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs'
import { resolve, dirname, join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const out = resolve(process.argv[2] || '')
if (!/^\d{4}-\d\d-\d\d-[\w-]+\/site$/.test(relative(join(root, 'scratch'), out)))
    throw Error('Use scratch/YYYY-MM-DD-pages/site')
const main = 'launcher/app/src/main/'
const assets = main + 'assets/'
function copy(source, destination) {
    const target = join(out, destination)
    mkdirSync(dirname(target), { recursive: true })
    cpSync(join(root, source), target)
}
// Page code: index.html, style.css, CREDITS.md, js/ modules and audio/. Pictures come from the repo below.
for (const f of ['index.html', 'style.css', 'CREDITS.md']) copy('site/' + f, f)
for (const f of readdirSync(join(root, 'site/js'))) {
    execFileSync(process.execPath, ['--input-type=module', '--check'], {
        input: readFileSync(join(root, 'site/js', f)),
    })
    copy('site/js/' + f, 'js/' + f)
}
copy('site/audio/bach.ogg', 'audio/bach.ogg')
for (const name of ['favicon.png', 'viewport-mark-96.png']) copy('site/assets/' + name, 'assets/' + name)
copy(main + 'res/font/outfit.ttf', 'fonts/outfit.ttf')
copy('launcher/FONT-LICENSE-OFL.txt', 'fonts/LICENSE.txt')
copy('theme/CREDITS.md', 'art/CREDITS.md')
for (const name of readdirSync(join(root, 'docs/screenshots')))
    if (/\.(webp|jpg|mp4)$/.test(name)) copy('docs/screenshots/' + name, 'media/' + name)
for (const folder of ['atlas', 'drift', 'shaders', 'weather', 'logos']) {
    for (const name of readdirSync(join(root, assets, folder))) {
        if (
            folder === 'shaders' &&
            !/^(quad\.vert|nowplaying_.*\.(vert|frag)|weather_sky\.(vert|frag))$/.test(name)
        )
            continue
        if (folder === 'logos' && !name.endsWith('-day.png')) continue
        if (folder === 'weather' && !['day.webp', 'volume.webp'].includes(name)) continue
        if (name === 'preview.jpg') continue
        copy(assets + folder + '/' + name, folder + '/' + name)
    }
}
const paintings = readFileSync(join(root, 'theme/wallpapers/captions.txt'), 'utf8')
    .trim()
    .split('\n')
    .map((row) => {
        const [file, title] = row.split('\t')
        if (!/^[\w.-]+\.jpg$/.test(file) || !title) throw Error('Invalid wallpaper entry')
        copy('theme/wallpapers/' + file, 'art/' + file)
        return { file: 'art/' + file, title }
    })
const logos = readdirSync(join(out, 'logos'))
    .sort()
    .map((file) => 'logos/' + file)
const gradle = readFileSync(join(root, 'launcher/app/build.gradle'), 'utf8')
const version = gradle.match(/versionName\s+['"]([^'"]+)/)[1]
const html = readFileSync(join(out, 'index.html'), 'utf8').replaceAll('{{version}}', version)
writeFileSync(join(out, 'index.html'), html)
writeFileSync(
    join(out, 'js/assets.js'),
    'export const paintings=' +
        JSON.stringify(paintings) +
        ';\nexport const logos=' +
        JSON.stringify(logos) +
        ';\n',
)
// Pages lets browsers cache files for 10 minutes, so a deploy could pair the new page with old
// CSS or modules. Stamping their URLs with a content hash makes every deploy load as one set.
const code = ['style.css', ...readdirSync(join(out, 'js')).sort().map((f) => 'js/' + f)]
const hash = createHash('sha256')
for (const f of code) hash.update(readFileSync(join(out, f)))
const stamp = '?v=' + hash.digest('hex').slice(0, 10)
for (const f of code.slice(1)) {
    const source = readFileSync(join(out, f), 'utf8')
    writeFileSync(join(out, f), source.replace(/(['"])\.\/([\w-]+\.js)\1/g, `$1./$2${stamp}$1`))
}
writeFileSync(
    join(out, 'index.html'),
    readFileSync(join(out, 'index.html'), 'utf8')
        .replace('href="style.css"', `href="style.css${stamp}"`)
        .replace('src="js/demo.js"', `src="js/demo.js${stamp}"`),
)
// Fail the build if a referenced capture, track or shader disappears.
for (const name of [
    'home-day',
    'home-night',
    'atlas',
    'album',
    'dock',
    'drift',
    'weather',
    'orbit',
    'tide',
    'prism',
    'inputs',
    'gallery-night',
    'settings-panel',
    'scenes',
    'screensaver',
]) {
    statSync(join(out, 'media', name + '.webp'))
}
for (const name of [
    'media/walkthrough.mp4',
    'media/walkthrough-poster.jpg',
    'shaders/quad.vert',
    'atlas/earth.frag',
    'drift/hull.bin',
    'drift/sky.frag',
    'shaders/weather_sky.frag',
    'shaders/weather_sky.vert',
])
    statSync(join(out, name))
for (const name of [
    'air.frag',
    'blit.frag',
    'prism.vert',
    'prism.frag',
    'flow.vert',
    'flow.frag',
    'rail.frag',
    'type.frag',
    'face.frag',
])
    statSync(join(out, 'shaders/nowplaying_' + name))
