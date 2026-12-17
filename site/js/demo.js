// Screenshot carousel and remote for the interactive tour. The live renderer overlays the selected capture.
import './tour.js'
const $ = (s) => document.querySelector(s)
const shot = (id) => 'media/' + id + '.webp'
const film = '<button class="play">Watch the film <span>0:45</span></button>'
const tryIt = '<a class="primary" href="#tour">Try it live ↓</a>'
const items = [
    ['home-night', 'Home'],
    ['dock', 'App dock'],
    ['atlas', 'Atlas'],
    ['drift', 'Drift'],
    ['orbit', 'Orbit'],
    ['tide', 'Tide'],
    ['prism', 'Prism'],
    ['weather', 'Weather'],
    ['home-day', 'Day'],
    ['gallery-night', 'Gallery'],
    ['scenes', '123'],
    ['inputs', 'Inputs'],
    ['settings-panel', 'Settings'],
]
const hero = $('#hero')
hero.innerHTML = `<div id="stars"><div class="horizon"></div></div>
 <div class="signal"><div class="intro">
 <small><span>✦</span> Viewport ${document.title.split(' ')[1]} &nbsp; / &nbsp; Google TV</small>
 <h1>A quieter <br><em>Home.</em></h1>
 <p>A private Google TV launcher. Your pictures, a clock, and your apps one press away.</p>
 <div class="actions">${tryIt}${film}</div></div>
 <div class="monitor" role="region" aria-label="TV preview">
 <div class="frame"><img class="tv" alt=""></div>
 <div class="readout"><span id="count"></span><div class="rail"></div><b id="channel" aria-live="polite"></b>
 <button aria-label="Previous scene">←</button><button aria-label="Next scene">→</button></div></div></div>
 <div class="choices" role="group" aria-label="Choose a scene"></div>`

let current = 0
$('.choices').innerHTML = items
    .map(
        ([id, name]) =>
            `<button aria-label="${name}"><img loading="lazy" alt="" src="${shot(id)}"><strong>${name}</strong></button>`,
    )
    .join('')
function select(i) {
    current = (i + items.length) % items.length
    const [id, name] = items[current]
    const img = $('#hero img')
    const changing = img.hasAttribute('src')
    img.src = shot(id)
    img.alt = name
    $('#count').textContent = String(current + 1).padStart(2, '0') + ' / ' + items.length
    $('#channel').textContent = name
    $('.rail').style.setProperty('--progress', ((current + 1) / items.length) * 100 + '%')
    const strip = $('.choices')
    const tile = strip.children[current]
    strip.scrollLeft = tile.offsetLeft - (strip.clientWidth - tile.clientWidth) / 2
    if (changing && !matchMedia('(prefers-reduced-motion: reduce)').matches)
        img.animate([{ opacity: 0.55 }, { opacity: 1 }], { duration: 320 })
    document
        .querySelectorAll('.choices button')
        .forEach((b, j) => b.setAttribute('aria-pressed', current === j))
}
document.querySelectorAll('.choices button').forEach((b, i) => (b.onclick = () => select(i)))
document
    .querySelectorAll('.readout button')
    .forEach((b, i) => (b.onclick = () => select(current + i * 2 - 1)))
select(0)
hero.addEventListener('keydown', (e) => {
    if (!['ArrowLeft', 'ArrowRight'].includes(e.key) || e.altKey || e.metaKey || e.ctrlKey) return
    e.preventDefault()
    e.stopPropagation()
    select(current + (e.key === 'ArrowLeft' ? -1 : 1))
    if (e.target.closest('.choices')) $('.choices').children[current].focus({ preventScroll: true })
})
{
    for (let i = 0; i < 230; i++) {
        const star = document.createElement('i')
        star.style.cssText =
            'left:' + Math.random() * 100 + '%;top:' + Math.random() * 100 + '%;opacity:' + Math.random()
        $('#stars').append(star)
    }
}
// A single dialog keeps the film out of the scene navigation.
const dialog = $('#film'),
    video = $('video')
$('.play').onclick = () => {
    dialog.showModal()
    video.play().catch(() => {})
}
$('.close').onclick = () => dialog.close()
dialog.onclick = (e) => {
    if (e.target === dialog) dialog.close()
}
dialog.onclose = () => video.pause()
