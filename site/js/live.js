// Only the demo screen animates. Each renderer is loaded on its first visit.
import { sample, playing } from './player.js'
const names = ['orbit', 'tide', 'prism', 'atlas', 'drift', 'weather']
const renderers = new Map()
const image = document.querySelector('#screen')
const reduced = matchMedia('(prefers-reduced-motion: reduce)')
let visible = false,
    request
function create(kind) {
    const canvas = document.createElement('canvas')
    canvas.className = 'tv live'
    const item = { canvas }
    canvas.addEventListener('webglcontextlost', () => {
        item.failed = true
        update()
    })
    const load = kind === 'music' ? import('./music.js') : import('./space.js')
    load.then((module) => module.createRenderer(canvas, kind))
        .then((draw) => {
            item.draw = draw
            update()
        })
        .catch((error) => {
            console.warn(kind, error)
            item.failed = true
            update()
        })
    return item
}
function update() {
    cancelAnimationFrame(request)
    const name = image.dataset.scene
    const id = names.indexOf(name)
    const kind = id < 3 ? 'music' : name
    for (const [key, item] of renderers) if (key !== kind || id < 0 || item.failed) item.canvas.remove()
    if (id < 0) image.parentElement.classList.remove('ready')
    if (document.hidden || !visible || id < 0) return
    if (!renderers.has(kind)) renderers.set(kind, create(kind))
    const { canvas, draw, failed } = renderers.get(kind)
    image.parentElement.classList.toggle('ready', !!draw && !failed)
    if (!draw || failed) return
    if (!canvas.isConnected) image.after(canvas)
    canvas.setAttribute('aria-label', 'Live ' + name)
    const w = Math.max(768, Math.min(1920, Math.round(image.clientWidth * devicePixelRatio)))
    if (w !== canvas.width) {
        canvas.width = w
        canvas.height = Math.round((w * 9) / 16)
    }
    let last = performance.now()
    function frame(now) {
        const dt = Math.min(0.05, (now - last) / 1000)
        last = now
        sample()
        draw(dt, id)
        if (!reduced.matches || playing()) request = requestAnimationFrame(frame)
    }
    frame(last)
}
new IntersectionObserver(([entry]) => {
    visible = entry.isIntersecting
    update()
}).observe(image)
new MutationObserver(update).observe(image, { attributes: true, attributeFilter: ['data-scene'] })
document.addEventListener('visibilitychange', update)
document.addEventListener('soundtrack', update)
reduced.addEventListener('change', update)
window.addEventListener('resize', update)
document.addEventListener('texture-ready', update)
