// Browser hosts for the Atlas globe and Drift flyby. Scene paths are illustrative.
import { bands } from './player.js'

async function load(url) {
    const response = await fetch(url)
    if (!response.ok) throw Error(url)
    return url.endsWith('.bin') ? response.arrayBuffer() : response.text()
}
async function image(url) {
    const img = new Image()
    img.src = url
    await img.decode()
    return img
}
// Full-screen triangles use the coordinate conventions of AtlasActivity and DriftActivity.
const triangle =
    '#version 300 es\nout vec2 p;void main(){p=vec2(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.);gl_Position=vec4(p,0,1);}'
const globe =
    '#version 300 es\nout vec2 uv;void main(){uv=vec2(gl_VertexID==1?2.:0.,gl_VertexID==2?2.:0.);gl_Position=vec4(uv*vec2(2,-2)+vec2(-1,1),0,1);}'

export async function createRenderer(canvas, kind) {
    const gl = canvas.getContext('webgl2', { alpha: false, antialias: false })
    if (!gl) throw Error('WebGL 2 unavailable')
    async function program(vertex, fragment) {
        const p = gl.createProgram()
        const folder = kind === 'weather' ? 'shaders' : kind
        const sources = await Promise.all([
            vertex.startsWith('#') ? vertex : load(folder + '/' + vertex),
            load(folder + '/' + fragment),
        ])
        sources.forEach((source, i) => {
            const s = gl.createShader(i ? gl.FRAGMENT_SHADER : gl.VERTEX_SHADER)
            gl.shaderSource(s, source)
            gl.compileShader(s)
            if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(s))
            gl.attachShader(p, s)
        })
        gl.linkProgram(p)
        if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(p))
        const u = {}
        for (let i = 0; i < gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS); i++) {
            const name = gl.getActiveUniform(p, i).name.replace('[0]', '')
            u[name] = gl.getUniformLocation(p, name)
        }
        return () => {
            gl.useProgram(p)
            return u
        }
    }
    function texture(unit, images) {
        const cube = Array.isArray(images)
        const target = cube ? gl.TEXTURE_CUBE_MAP : gl.TEXTURE_2D
        gl.activeTexture(gl.TEXTURE0 + unit)
        gl.bindTexture(target, gl.createTexture())
        function upload(img, i) {
            gl.texImage2D(
                cube ? gl.TEXTURE_CUBE_MAP_POSITIVE_X + i : target,
                0,
                gl.RGBA,
                gl.RGBA,
                gl.UNSIGNED_BYTE,
                img,
            )
        }
        if (cube) images.forEach(upload)
        else upload(images)
        gl.generateMipmap(target)
    }
    let t = 0
    const panel = document.querySelector('.preview')
    if (kind === 'weather') {
        const [sky, day, clouds] = await Promise.all([
            program('weather_sky.vert', 'weather_sky.frag'),
            image('weather/day.webp'),
            image('weather/volume.webp'),
        ])
        texture(0, day)
        texture(1, clouds)
        const u = sky()
        gl.uniform1i(u.clouds, 1)
        gl.uniform1i(u.code, 2)
        return (dt) => {
            t += dt * 1.35
            gl.viewport(0, 0, canvas.width, canvas.height)
            gl.uniform3f(u.drift, (t / 460) % 1, (t / 265) % 1, (t / 172) % 1)
            gl.drawArrays(gl.TRIANGLES, 0, 3)
        }
    }
    if (kind === 'atlas') {
        const [earth, photo, day, night, sky, art] = await Promise.all([
            program(globe, 'earth.frag'),
            program('photo.vert', 'photo.frag'),
            image('atlas/daymap.jpg'),
            image('atlas/nightmap.jpg'),
            image('drift/face4.jpg'),
            image(panel.dataset.art),
        ])
        const empty = document.createElement('canvas')
        empty.width = empty.height = 1
        ;[day, night, sky, empty, art].forEach((img, i) => texture(i, img))
        const u = earth()
        ;['daymap', 'nightmap', 'sky', 'marks'].forEach((name, i) => gl.uniform1i(u[name], i))
        let current = art.getAttribute('src'),
            lon = 2.438,
            lat = 0.622
        function aim() {
            const url = panel.dataset.art
            if (url !== current) {
                current = url
                image(url)
                    .then((next) => {
                        if (url !== current) return
                        gl.activeTexture(gl.TEXTURE4)
                        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, next)
                        gl.generateMipmap(gl.TEXTURE_2D)
                        document.dispatchEvent(new Event('texture-ready'))
                    })
                    .catch(() => {
                        console.warn('Atlas artwork unavailable')
                    })
            }
            const x = (Number(panel.dataset.lon) * Math.PI) / 180,
                y = (Number(panel.dataset.lat) * Math.PI) / 180
            gl.uniform3f(u.target, Math.sin(x) * Math.cos(y), Math.sin(y), Math.cos(x) * Math.cos(y))
            return [x, y]
        }
        const card = photo()
        gl.uniform1i(card.photo, 4)
        gl.uniform4f(card.crop, 1, 0.86, 0, 0)
        gl.enable(gl.BLEND)
        gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA)
        return (dt) => {
            t += dt
            gl.viewport(0, 0, canvas.width, canvas.height)
            earth()
            const [x, yaw] = aim()
            const travel = dt ? 1 - Math.exp(-dt * 3) : 1
            lon += Math.atan2(Math.sin(x - lon), Math.cos(x - lon)) * travel
            lat += (yaw - lat) * travel
            const theta = lon + 0.48 * Math.sin(t * 0.155),
                phi = lat - 0.15 + 0.06 * Math.cos(t * 0.28)
            const s = Math.sin(theta),
                c = Math.cos(theta),
                a = Math.sin(phi),
                b = Math.cos(phi)
            gl.uniformMatrix3fv(u.basis, false, [c, 0, -s, -a * s, b, -a * c, b * s, a, b * c])
            gl.uniform1f(u.t, t)
            gl.drawArrays(gl.TRIANGLES, 0, 3)
            photo()
            const y = 475 + 12 * Math.cos(t * 0.43)
            gl.uniform2f(card.glassTime, 1, t)
            for (const sign of [-1, 1]) {
                gl.uniform4f(card.rect, 1400, y + (sign < 0 ? 506 : 0), 842, 500)
                gl.uniform4f(card.pose, 0.12 * Math.sin(t * 0.34), 0.02 * Math.cos(t * 0.31), 1, sign)
                gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
            }
        }
    }
    const [sky, hull, glow, mesh, cloud, ...faces] = await Promise.all([
        program(triangle, 'sky.frag'),
        program('hull.vert', 'hull.frag'),
        program('hull.vert', 'glow.frag'),
        load('drift/hull.bin'),
        image('drift/cloud.jpg'),
        ...Array.from({ length: 6 }, (_, i) => image('drift/face' + i + '.jpg')),
    ])
    texture(0, faces)
    texture(1, cloud)
    const u = sky()
    gl.uniform1i(u.sky, 0)
    gl.uniform1i(u.cloud, 1)
    function geometry(data) {
        const vao = gl.createVertexArray()
        gl.bindVertexArray(vao)
        gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
        gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 0, 0)
        return vao
    }
    const ship = geometry(new Float32Array(mesh))
    const jets = geometry(new Float32Array([-0.49, 0.012, -1.03, 5, 0.49, 0.012, -1.03, 5]))
    gl.blendFunc(gl.ONE, gl.ONE)
    const moons = [
        -2, 0.8, 3.4, 0.16, 2, 0.38, 4, 0.08, -1.6, -0.74, 2.3, 0.08, 1.6, -0.6, 3, 0.14, 1.3, 1.4, 4, 0.1,
        -0.2, 0.9, 3, 0.05,
    ]
    gl.uniform4fv(u.moons, moons)
    let turn = 0,
        height = 0,
        gear = 0
    panel.addEventListener('helm', ({ detail: key }) => {
        if (key === 'OK') gear = (gear + 1) % 3
        turn += key === '←' ? -0.14 : key === '→' ? 0.14 : 0
        height = Math.max(-0.8, Math.min(0.8, height + (key === '↑' ? 0.14 : key === '↓' ? -0.14 : 0)))
        document.dispatchEvent(new Event('texture-ready'))
    })
    // Project the scene's six moon directions onto the browser's compact radar.
    function radar(angle) {
        const group = document.getElementById('targets')
        if (!group) return
        if (!group.childElementCount) {
            group.innerHTML = Array.from(
                { length: 6 },
                () => '<circle r="4" stroke="white" fill="#ff9165"/>',
            ).join('')
        }
        const speed = document.getElementById('speed')
        const value = ['0.001 c', '0.01 c', '0.1 c'][gear]
        if (speed.textContent !== value) speed.textContent = value
        for (let i = 0; i < 6; i++) {
            const [x, y, z] = moons.slice(i * 4, i * 4 + 3)
            const scale = 83 / Math.hypot(x, y, z)
            group.children[i].setAttribute('cx', (x * Math.cos(angle) - z * Math.sin(angle)) * scale)
            group.children[i].setAttribute('cy', (z * Math.sin(height) - y * Math.cos(height)) * scale)
        }
    }
    return (dt) => {
        t += dt * (1 + gear)
        const angle = turn + 0.16 * Math.sin(t * 0.19),
            s = Math.sin(angle),
            c = Math.cos(angle)
        const v = Math.cos(height),
            w = Math.sin(height)
        const camera = [c, 0, -s, -s * w, v, -c * w, s * v, w, c * v]
        radar(angle)
        gl.viewport(0, 0, canvas.width, canvas.height)
        gl.disable(gl.BLEND)
        gl.disable(gl.DEPTH_TEST)
        gl.bindVertexArray(null)
        sky()
        gl.uniformMatrix3fv(u.camera, false, camera)
        gl.uniform4f(u.state, t, 0, 0, 0)
        gl.uniform1f(u.year, 0.08 * t)
        gl.uniform3f(u.center, 0.62, 0.44 + 0.13 * Math.cos(t * 0.31), 3.6)
        gl.drawArrays(gl.TRIANGLES, 0, 3)
        gl.clear(gl.DEPTH_BUFFER_BIT)
        gl.enable(gl.DEPTH_TEST)
        const helm = [
            0.23 * Math.sin(t * 0.48),
            -0.17 * Math.cos(t * 0.35),
            0.08 * Math.cos(t * 0.66),
            0.38 + 0.25 * Math.cos(t * 0.89),
        ]
        const h = hull()
        gl.bindVertexArray(ship)
        gl.uniform4fv(h.helm, helm)
        gl.uniform1f(h.age, -1)
        gl.uniformMatrix3fv(h.camera, false, camera)
        gl.uniform4f(h.music, bands[12], bands[25], bands[38], t * 0.1)
        gl.uniform3fv(h.lamps, [0.7, 0.8, 1, 1, 0.6, 0.2, 0.5, 0.9, 1])
        gl.drawArrays(gl.TRIANGLES, 0, mesh.byteLength / 16)
        gl.disable(gl.DEPTH_TEST)
        gl.enable(gl.BLEND)
        const g = glow()
        gl.bindVertexArray(jets)
        gl.uniform4fv(g.helm, helm)
        gl.uniform1f(g.age, -1)
        gl.drawArrays(gl.POINTS, 0, 2)
    }
}
