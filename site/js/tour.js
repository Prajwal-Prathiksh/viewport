// Browser controls and HUD for the public demo. No network, device or location data is needed.
import { paintings, logos } from './assets.js'
import { playing, custom } from './player.js'
import './live.js'

const $ = (s) => document.querySelector(s)
const overlay = $('#overlay'),
    screen = $('#screen'),
    panel = $('.preview')
const tracks = ['orbit', 'tide', 'prism']
const scenes = ['gallery', 'atlas', 'drift']
const names = {
    home: 'Home',
    atlas: 'Atlas',
    drift: 'Drift',
    orbit: 'Orbit',
    tide: 'Tide',
    prism: 'Prism',
    gallery: 'Gallery',
}
const routes = ['home', 'atlas', 'drift', ...tracks]
const hints = {
    home: '← → Art · ↑ Weather · ↓ Music · OK Apps',
    weather: '↓ Back to Home',
    dock: '← → Browse apps · ↶ Back',
    atlas: '← → Travel · OK View art',
    drift: 'Arrows to steer · OK Speed',
    album: '← → Browse · ↶ Globe',
    gallery: '← → Art · ↶ Home',
}
const labels = ['Blu-ray', 'Prime Video', 'Apple TV', 'YouTube', 'Netflix', 'Spotify']
const format = (date, opts) => date.toLocaleDateString('en-US', opts)
const picker = $('#picker')
picker.innerHTML = routes.map((id) => `<button data-id="${id}">${names[id]}</button>`).join('')
let state = 'home',
    painting = 3,
    scene = 1,
    app = 0,
    place = 0,
    rotation
const step = (i, d, n) => (i + d + n) % n
const places = [
    ['Kanagawa', 'Japan', 35.4, 139.6],
    ['Giverny', 'France', 49.08, 1.53],
    ['Sierra Nevada', 'California', 37.75, -119.6],
    ['Rügen', 'Germany', 54.44, 13.4],
    ['Hudson Valley', 'New York', 42.2, -73.9],
]
const radar = `<div class="radar"><svg viewBox="-100 -100 200 200" aria-hidden="true">
 <g stroke="#72dcff" stroke-width=".8" fill="none" opacity=".7"><circle r="92"/><circle r="86"/>
 <ellipse rx="86" ry="32"/><ellipse rx="36" ry="86"/><ellipse rx="67" ry="86"/>
 <path d="M0 -96V96M-96 0H96M-76 -40Q0 -80 76 -40M-76 40Q0 80 76 40"/></g>
 <g id="targets"></g><path d="M0 -10L-6 6 0 3 6 6Z" fill="white"/></svg>
 <div><b id="speed"></b><br>PLANET　260K<br>AZURE　141K<br>EMBER　100K<br>NYX　　 48K<br>MIST　　25K</div></div>`

function clock() {
    const date = new Date()
    if ($('#clock')) $('#clock').textContent = date.toTimeString().slice(0, 5)
    if ($('#date')) $('#date').textContent = format(date, { weekday: 'long', month: 'long', day: 'numeric' })
}
setInterval(clock, 1000)
function music() {
    const card = $('.song')
    if (!card) return
    card.hidden = !playing() || !['home', 'atlas', 'drift', 'gallery'].includes(state)
    card.querySelector('b').textContent = custom() ? 'Local audio' : 'Prelude in C major'
    card.querySelector('span').textContent = custom() ? 'From your device' : 'J. S. Bach · Kimiko Ishizaka'
}
document.addEventListener('soundtrack', music)

// A representative forecast uses the viewer's calendar. No city lookup or live weather requests.
function forecast() {
    const now = new Date()
    const days = [18, 19, 17, 13, 16, 17, 18]
        .map((temp, i) => {
            const d = new Date(now)
            d.setDate(d.getDate() + i)
            return `<div><span>${i ? format(d, { weekday: 'short' }) : 'Today'}</span><span>${['⛅', '☀', '☁', '☂', '☁', '⛅', '☀'][i]}</span>${temp - 8}° <i style="width:${temp / 3}cqw"></i> ${temp}°</div>`
        })
        .join('')
    return `<div class="forecast"><div id="date"></div><strong>15°</strong>Partly cloudy<p>H 18°　 L 10°</p>
 <div class="hours">${[15, 17, 18, 16, 15, 13].map((v, i) => `<span>${i ? String((now.getHours() + i * 2) % 24).padStart(2, '0') + ':00' : 'Now'}<br>${v}°</span>`).join('')}</div>
 <div class="week">7-DAY FORECAST${days}</div><div class="sample">Sample forecast</div></div>`
}
function display(next) {
    const previous = state
    state = next
    clearTimeout(rotation)
    panel.dataset.mode = state
    const isHome = ['home', 'gallery', 'dock'].includes(state)
    const id = state
    const art = paintings[painting]
    const src = isHome ? art.file : state === 'album' ? paintings[place].file : 'media/' + id + '.webp'
    if (screen.getAttribute('src') !== src) screen.src = src
    screen.alt = isHome ? art.title : names[state] || state
    screen.dataset.scene = state
    const shortcut = state === 'album' ? 'atlas' : isHome || state === 'weather' ? 'home' : state
    for (const b of picker.children) b.setAttribute('aria-pressed', b.dataset.id === shortcut)
    $('#status').textContent =
        state === 'scenes'
            ? '‹ ' + names[scenes[scene]] + ' › · OK Open'
            : hints[state] || '↓ Change design · OK Play / pause'
    let body = ''
    if (isHome) {
        body =
            '<div id="clock"></div><div id="date"></div><div class="condition">☁　15°　Partly cloudy　↑</div><div class="caption"></div>'
        if (state === 'dock')
            body +=
                '<div class="dock">' +
                logos
                    .map(
                        (l, i) => `<img src="${l}" alt="${labels[i]}" class="${app === i ? 'focused' : ''}">`,
                    )
                    .join('') +
                '</div>'
        else if (!matchMedia('(prefers-reduced-motion: reduce)').matches)
            rotation = setTimeout(() => press('→'), 30000)
    } else if (state === 'weather') body = forecast()
    else if (state === 'scenes')
        body =
            '<div class="overview"><strong>Screensavers</strong><div>' +
            scenes
                .map(
                    (name, i) =>
                        `<figure class="${i === scene ? 'current' : ''}"><img src="media/${i === 0 ? 'screensaver' : name}.webp" alt=""><figcaption>${names[name]}</figcaption></figure>`,
                )
                .join('') +
            '</div></div>'
    else if (state === 'atlas' || state === 'album') {
        const [name, region, lat, lon] = places[place]
        body = `<div class="place">${name}<span>${region}</span></div>`
        panel.dataset.lat = lat
        panel.dataset.lon = lon
        panel.dataset.art = paintings[place].file
    } else if (state === 'drift') body = radar
    overlay.innerHTML =
        body +
        '<div class="song" hidden><img src="art/04-friedrich-moonrise-sea.jpg" alt=""><div><b></b><span></span></div></div>'
    if ($('.caption')) $('.caption').textContent = state === 'dock' ? labels[app] : art.title
    music()
    clock()
    if (
        (previous !== next || (isHome && state !== 'dock')) &&
        !matchMedia('(prefers-reduced-motion: reduce)').matches
    )
        panel.animate(
            [
                { opacity: 0.5, transform: 'translateY(' + (next === 'weather' ? '10' : '-4') + 'px)' },
                { opacity: 1, transform: 'none' },
            ],
            { duration: 300, easing: 'ease-out' },
        )
}
function press(key) {
    const d = key === '←' ? -1 : 1
    const side = key === '←' || key === '→'
    let next = state
    if (key === 'Home') next = 'home'
    else if (key === 'Back') next = state === 'album' ? 'atlas' : 'home'
    else if (key === '123') {
        scene = 1
        next = 'scenes'
    } else if (state === 'scenes') {
        if (side) scene = step(scene, d, 3)
        if (key === 'OK') next = scenes[scene]
    } else if (state === 'home' || state === 'gallery') {
        if (side) painting = step(painting, d, paintings.length)
        next = { '↑': 'weather', '↓': 'orbit', OK: 'dock' }[key] || state
    } else if (state === 'weather' && key === '↓') next = 'home'
    else if (tracks.includes(state)) {
        if (side || key === '↓') next = tracks[step(tracks.indexOf(state), d, 3)]
        if (key === '↑') next = 'home'
        if (key === 'OK') $('.toggle').click()
    } else if (state === 'dock' && side) app = step(app, d, logos.length)
    else if (state === 'atlas' || state === 'album') {
        if (side) place = step(place, d, places.length)
        if (key === 'OK') next = state === 'atlas' ? 'album' : 'atlas'
    } else if (state === 'drift') {
        panel.dispatchEvent(new CustomEvent('helm', { detail: key }))
        return
    }
    if (state !== next || !tracks.includes(state)) display(next)
}
for (const b of picker.children) b.onclick = () => display(b.dataset.id)
for (const b of document.querySelectorAll('#remote button')) b.onclick = () => press(b.dataset.key)
document.addEventListener('keydown', (e) => {
    const rect = screen.getBoundingClientRect()
    if (
        $('#film').open ||
        rect.bottom < 100 ||
        rect.top > innerHeight * 0.7 ||
        e.target.closest('#player,#hero') ||
        e.altKey ||
        e.metaKey ||
        e.ctrlKey
    )
        return
    const key = {
        ArrowUp: '↑',
        ArrowDown: '↓',
        ArrowLeft: '←',
        ArrowRight: '→',
        Escape: 'Back',
        Enter: 'OK',
    }[e.key]
    if (!key || (e.key === 'Enter' && e.target.closest('button,a'))) return
    e.preventDefault()
    press(key)
})
display(location.hash === '#scenes' ? 'atlas' : location.hash === '#music' ? 'prism' : 'home')
if (['#music', '#scenes'].includes(location.hash)) location.replace('#tour')
