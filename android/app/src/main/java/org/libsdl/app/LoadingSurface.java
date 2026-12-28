package org.libsdl.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import androidx.annotation.RequiresApi;

/** Keeps SDL's native window valid while Android replaces the visible SurfaceView. */
@RequiresApi(Build.VERSION_CODES.Q)
final class LoadingSurface extends SDLSurface {
    private SurfaceControl layer;
    private volatile Surface renderSurface;
    private boolean detached;
    private final SDLActivity activity;

    LoadingSurface(SDLActivity activity) {
        super(activity);
        this.activity = activity;
    }

    boolean canRetain() {
        return renderSurface != null && mIsSurfaceReady;
    }

    boolean isDetachedForLoading() {
        return detached;
    }

    @Override public Surface getNativeSurface() {
        Surface surface = renderSurface;
        return surface != null ? surface : super.getNativeSurface();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        boolean retained = detached;
        detached = false;
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            if (!retained) {
                layer = new SurfaceControl.Builder().setName("tML game")
                    .setParent(getSurfaceControl()).setFormat(PixelFormat.OPAQUE)
                    .setBufferSize(Math.max(1, getWidth()), Math.max(1, getHeight())).build();
                renderSurface = new Surface(layer);
            }
            transaction.reparent(layer, getSurfaceControl()).setLayer(layer, 1)
                .setVisibility(layer, true).apply();
            // Satisfy SurfaceView's first-buffer synchronization. SDL draws on its child.
            Canvas canvas = holder.lockCanvas();
            if (canvas != null) {
                try { canvas.drawColor(Color.BLACK); } finally { holder.unlockCanvasAndPost(canvas); }
            }
        } catch (RuntimeException failure) {
            Log.w("SDL", "Game surface unavailable; using the holder surface", failure);
            if (retained) super.surfaceDestroyed(holder);
            releaseLayer();
            retained = false;
        }
        if (!retained) super.surfaceCreated(holder);
        SDLActivity.nativeSetenv("TML_BACKGROUND_MOD_LOAD", "0");
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (layer != null && width > 0 && height > 0 && !shouldSkipSurfaceChange(width, height)) {
            try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
                transaction.setBufferSize(layer, width, height).apply();
            }
        }
        super.surfaceChanged(holder, format, width, height);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (activity.keepLoadingInBackground() && canRetain()) {
            SDLActivity.nativeSetenv("TML_BACKGROUND_MOD_LOAD", "1");
            try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
                transaction.setVisibility(layer, false).reparent(layer, null).apply();
            }
            detached = true;
            return;
        }
        super.surfaceDestroyed(holder);
        releaseLayer();
    }

    void finishBackgroundLoad() {
        if (detached) {
            detached = false;
            super.surfaceDestroyed(getHolder());
            releaseLayer();
        }
    }

    private void releaseLayer() {
        if (renderSurface != null) renderSurface.release();
        renderSurface = null;
        if (layer != null) layer.release();
        layer = null;
    }
}
