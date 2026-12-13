package com.viewport.tv;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.view.Choreographer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The sky renders on its own compositor surface behind the gallery, so its motion during a transition is never
 * copied into the launcher's Canvas; HWUI moves only the photograph and the instruments.
 * Removing this view detaches the GL thread and releases its unshared context.
 */
final class WeatherSurface extends GLSurfaceView implements GLSurfaceView.Renderer {
    private final WeatherSky sky;
    private final Runnable ready, failed;
    private boolean first, unavailable, moving, paced, odd;
    private final Choreographer.FrameCallback pacer = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!paced) return;
            odd = !odd;
            if (odd) requestRender();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    WeatherSurface(Context context, WeatherScene scene, Runnable ready, Runnable failed) {
        super(context);
        this.ready = ready;
        this.failed = failed;
        sky = new WeatherSky(context.getAssets());
        sky.scene = scene;
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 0, 0, 0);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    void scene(WeatherScene scene) {
        sky.scene = scene;
    }

    /** Main thread. Continuous frames once the level is up; one held buffer while it is being prepared. */
    void play(boolean running) {
        paced = false;
        start(running);
        setRenderMode(running ? RENDERMODE_CONTINUOUSLY : RENDERMODE_WHEN_DIRTY);
    }

    /**
     * Main thread. Frames on every second vsync while HWUI moves the photograph over the sky: the sky and the
     * glide each at 60 fps exceed this TV's GPU, and the glide then drops to 30 fps. The sky's clock keeps real
     * time at either rate, so the switch to {@link #play} changes only smoothness, never position.
     */
    void glide() {
        start(true);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        if (paced) return;
        paced = true;
        Choreographer.getInstance().postFrameCallback(pacer);
    }

    /** Restarts the sky's clock only when it leaves the held buffer, so a change of rate never stalls the motion. */
    private void start(boolean running) {
        if (running && !moving) queueEvent(sky::beginTiming);
        moving = running;
    }

    @Override
    protected void onDetachedFromWindow() {
        paced = false;
        super.onDetachedFromWindow();
    }

    /** A driver that rejects the shaders leaves the gallery intact. */
    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        first = true;
        try {
            sky.create();
        } catch (RuntimeException e) {
            unavailable = true;
            post(failed);
        }
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        sky.resize(width, height);
    }

    /** Wait for the first complete draw before uncovering the surface. */
    @Override
    public void onDrawFrame(GL10 gl) {
        if (unavailable) return;
        sky.draw();
        if (first) {
            first = false;
            postOnAnimation(ready);
        }
    }
}
