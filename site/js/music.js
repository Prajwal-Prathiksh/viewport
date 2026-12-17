// The launcher's six rendering passes, shared by Orbit, Tide and Prism.
import { bands, position, playing, custom } from './player.js'
async function textures() {
    const image = new Image()
    image.src = 'art/04-friedrich-moonrise-sea.jpg'
    await Promise.all([
        image.decode(),
        document.fonts.load('500 70px Outfit'),
        document.fonts.load('300 40px Outfit'),
    ])
    function surface(w, h) {
        const c = document.createElement('canvas')
        c.width = w
        c.height = h
        return c.getContext('2d')
    }
    const cover = surface(480, 480)
    cover.drawImage(image, (image.width - image.height) / 2, 0, image.height, image.height, 0, 0, 480, 480)
    const words = surface(2048, 400)
    function sheet(local) {
        words.clearRect(0, 0, 2048, 400)
        for (const row of [0, 1]) {
            const x = row ? 8 : 640
            words.textAlign = row ? 'left' : 'center'
            words.fillStyle = 'white'
            words.font = '500 ' + (row ? 83 : 70) + 'px Outfit'
            words.letterSpacing = '-1.75px'
            words.fillText(local ? 'Local audio' : 'Prelude in C major', x, 100 + 200 * row, 920)
            words.fillStyle = '#ffffffcf'
            words.font = '300 ' + (row ? 46 : 40) + 'px Outfit'
            words.letterSpacing = '.32px'
            words.fillText(local ? 'From your device' : 'J. S. Bach  ·  Kimiko Ishizaka', x, 163 + 200 * row)
        }
        const copy = document.createElement('canvas')
        copy.width = 2048
        copy.height = 400
        copy.getContext('2d').drawImage(words.canvas, 0, 0)
        return copy
    }
    return [cover.canvas, sheet(false), sheet(true)]
}

// Follow NowPlayingRenderer's pass order, blend modes and 1920 × 1080 coordinates.
export async function createRenderer(canvas) {
    const gl = canvas.getContext('webgl2', { alpha: false, antialias: false })
    if (!gl) throw Error('WebGL 2 unavailable')
    const names = ['air', 'blit', 'prism', 'rail', 'face', 'type', 'flow']
    const files = [
        'quad.vert',
        'nowplaying_prism.vert',
        'nowplaying_flow.vert',
        ...names.map((n) => 'nowplaying_' + n + '.frag'),
    ]
    const shaders = await Promise.all(
        files.map(async (file) => {
            const response = await fetch('shaders/' + file)
            if (!response.ok) throw Error(file)
            const shader = gl.createShader(file.endsWith('vert') ? gl.VERTEX_SHADER : gl.FRAGMENT_SHADER)
            gl.shaderSource(shader, await response.text())
            gl.compileShader(shader)
            return shader
        }),
    )
    const programs = names.map((name, i) => {
        const p = gl.createProgram()
        gl.attachShader(p, shaders[name === 'flow' ? 2 : Number(name === 'prism')])
        gl.attachShader(p, shaders[i + 3])
        gl.linkProgram(p)
        if (!gl.getProgramParameter(p, gl.LINK_STATUS))
            throw Error(
                name + ': ' + gl.getProgramInfoLog(p) + shaders.map((s) => gl.getShaderInfoLog(s)).join(''),
            )
        const uniforms = {}
        for (let j = 0; j < gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS); j++) {
            const key = gl.getActiveUniform(p, j).name.replace('[0]', '')
            uniforms[key] = gl.getUniformLocation(p, key)
        }
        return [p, uniforms]
    })
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0, 0, 1, 0, 0, 1, 1, 1]), gl.STATIC_DRAW)
    gl.enableVertexAttribArray(0)
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0)
    function texture(source) {
        const tex = gl.createTexture()
        gl.bindTexture(gl.TEXTURE_2D, tex)
        for (const param of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T])
            gl.texParameteri(gl.TEXTURE_2D, param, gl.CLAMP_TO_EDGE)
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR)
        if (source) gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source)
        else gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 480, 270, 0, gl.RGBA, gl.UNSIGNED_BYTE, null)
        return tex
    }
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true)
    const [cover, words, localWords] = (await textures()).map(texture)
    const atmosphere = texture()
    const layer = gl.createFramebuffer()
    gl.bindFramebuffer(gl.FRAMEBUFFER, layer)
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, atmosphere, 0)
    if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE)
        throw Error('Atmosphere framebuffer')
    // Fixed accents approximate Android's artwork palette for this one cover.
    const a = [0.39, 0.55, 1],
        b = [1, 0.66, 0.32]
    let t = 2.6,
        energy = 0.36,
        gain = 0.9,
        u
    function use(index) {
        const [program, locations] = programs[index]
        gl.useProgram(program)
        u = locations
        gl.uniform3fv(u.a ?? null, a)
        gl.uniform3fv(u.b ?? null, b)
        gl.uniform1f(u.t ?? null, t)
        gl.uniform1f(u.lit, index === 0 ? 1 : 0.77 + 0.23 * gain)
    }
    function quad(x, y, w, h) {
        gl.uniform4f(u.uRect, x, y, w, h)
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
    }
    function bind(tex) {
        gl.bindTexture(gl.TEXTURE_2D, tex)
    }
    const amp = new Float32Array(64)
    return (dt, variant) => {
        const tide = variant === 1
        const amount = position()
        const levels = bands
        const target = playing() ? 0.96 : 0
        gain += (target - gain) * (1 - Math.exp(-dt * (target > gain ? 6.5 : 8.5)))
        let sum = 0
        for (let i = 0; i < 64; i++) sum += amp[i] = levels[i] * gain
        energy += (sum / 64 - energy) * Math.min(1, dt * 7)
        t += dt * (0.15 + 0.85 * gain + 0.29 * energy)
        gl.disable(gl.BLEND)
        gl.bindFramebuffer(gl.FRAMEBUFFER, layer)
        gl.viewport(0, 0, 480, 270)
        use(0)
        gl.uniform1f(u.energy, energy)
        gl.uniform1f(u.mode, +tide)
        quad(0, 0, 1920, 1080)
        gl.bindFramebuffer(gl.FRAMEBUFFER, null)
        gl.viewport(0, 0, canvas.width, canvas.height)
        use(1)
        bind(atmosphere)
        gl.uniform1f(u.alpha, 1)
        quad(0, 0, 1920, 1080)
        gl.enable(gl.BLEND)
        gl.blendFuncSeparate(gl.ONE, gl.ONE, gl.ZERO, gl.ONE)
        use(variant === 2 ? 2 : 6)
        gl.uniform1f(u.gain, gain)
        gl.uniform1fv(u.amp, amp)
        if (variant === 2) gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 112)
        else {
            gl.disableVertexAttribArray(0)
            gl.uniform1i(u.variant, variant)
            gl.uniform1f(u.energy, energy)
            gl.uniform1i(u.dust, 0)
            gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 770, 36)
            gl.uniform1i(u.dust, 1)
            gl.drawArrays(gl.POINTS, 0, 3700)
            gl.enableVertexAttribArray(0)
        }
        use(3)
        gl.uniform1f(u.amount, amount)
        if (tide) quad(850, 876, 918, 56)
        else quad(574, 929, 772, 56)
        gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
        use(4)
        bind(cover)
        const x = tide ? 455 : 960,
            r = tide ? 296 : 243
        const y = (tide ? 508 : 415) + Math.sin(t * 0.71) * 4
        gl.uniform4f(u.box, x, y, r, 1)
        gl.uniform1f(u.fade, 1)
        gl.uniform1f(u.corner, 22)
        quad(x - r - 86, y - r - 86, 2 * r + 172, 2 * r + 172)
        use(5)
        bind(custom() ? localWords : words)
        gl.uniform1f(u.mode, +tide)
        gl.uniform1f(u.fade, 1)
        gl.uniform4f(u.uTitle, 0, 1, 0, 0)
        gl.uniform4f(u.uArtist, 0, 1, 0, 0)
        quad(tide ? 866 : 320, tide ? 211 : 696, 1280, 200)
    }
}
