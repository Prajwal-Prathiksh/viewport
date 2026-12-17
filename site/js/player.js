// A single opt-in soundtrack drives every visible scene. Local files stay on this device.
const player = document.querySelector('#player')
const audio = player.querySelector('audio')
const pick = player.querySelector('input[type=file]')
const seek = player.querySelector('input[type=range]')
const title = player.querySelector('b')
const toggle = player.querySelector('.toggle')
const time = player.querySelector('output')
const back = player.querySelector('.bach')
let ctx, analyser, bins, fileURL
export const bands = new Float32Array(64)
export const position = () => audio.currentTime / audio.duration || 0
export const playing = () => !audio.paused
export const custom = () => !!fileURL
export function sample() {
    if (!playing() || !analyser) {
        bands.fill(0)
        return
    }
    analyser.getByteFrequencyData(bins)
    for (let i = 0; i < 64; i++) {
        const bin = Math.round(2 * Math.pow(360, i / 63))
        bands[i] = bins[bin] / 255
    }
}
function notify() {
    toggle.textContent = playing() ? 'Ⅱ' : '▶'
    toggle.setAttribute('aria-label', playing() ? 'Pause music' : 'Play music')
    document.dispatchEvent(new Event('soundtrack'))
}
function stamp(t) {
    return Math.floor(t / 60) + ':' + String(Math.floor(t % 60)).padStart(2, '0')
}
audio.ontimeupdate = () => {
    seek.value = position() * 1000
    time.textContent = stamp(audio.currentTime)
}
seek.oninput = () => {
    const fraction = seek.value / 1000
    if (audio.duration) audio.currentTime = audio.duration * fraction
    else {
        audio.onloadedmetadata = () => {
            audio.currentTime = audio.duration * fraction
            audio.onloadedmetadata = null
        }
        if (!audio.readyState) audio.load()
    }
}
audio.onplay = audio.onpause = audio.onseeked = notify
audio.volume = 0.55
export async function play() {
    try {
        if (!ctx) {
            ctx = new AudioContext()
            analyser = ctx.createAnalyser()
            analyser.fftSize = 2048
            analyser.smoothingTimeConstant = 0.72
            analyser.minDecibels = -88
            analyser.maxDecibels = -23
            bins = new Uint8Array(analyser.frequencyBinCount)
            ctx.createMediaElementSource(audio).connect(analyser).connect(ctx.destination)
        }
        await ctx.resume()
        await audio.play()
    } catch {
        title.textContent = 'Playback failed · choose another file'
    }
}
function toggleMusic() {
    if (playing()) audio.pause()
    else play()
}
toggle.onclick = toggleMusic
const menu = player.querySelector('details')
document.addEventListener('click', (e) => {
    if (!menu.querySelector('summary').contains(e.target)) menu.open = false
})
document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') menu.open = false
})
document.querySelector('video').onplay = () => audio.pause()
function choose(file) {
    audio.pause()
    if (fileURL) URL.revokeObjectURL(fileURL)
    fileURL = file ? URL.createObjectURL(file) : null
    audio.src = fileURL || 'audio/bach.ogg'
    title.textContent = file ? file.name : 'Bach · Prelude in C major'
    back.hidden = !file
    notify()
    play()
}
back.onclick = () => choose(null)
pick.onchange = () => {
    if (pick.files[0]) choose(pick.files[0])
    pick.value = ''
}
document.querySelector('.local').onclick = () => pick.click()
