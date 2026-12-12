/*
 * Copyright 2026 icysymmetra/tiktok-patches-for-morphe contributors
 * https://github.com/icysymmetra/tiktok-patches-for-morphe
 */
package app.morphe.extension.tiktok.feed;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.tiktok.settings.Settings;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Lets the top and the bottom of every feed video fade into black, so a hard edge of the picture
 * does not stay lit in one place on an OLED screen. The widths are set in pixels, apart for the
 * top and the bottom.
 *
 * <p>The fade is drawn as the foreground of the video's own view, not as a panel over the screen:
 * it is part of the video and moves with it. TikTok does not let the picture itself be masked.
 * Length, strength, curve and colour of each edge are set in the editor's Edges tab.
 */
final class OledVideoEdges {
    private static final String[] PLAYER_VIEW = {"player_view"};
    private static final Map<View, Drawable> PUT = new WeakHashMap<>();

    private OledVideoEdges() {
    }

    /** {@code allowed} is false under Pause and without the overlay patch. */
    static void pass(Activity activity, boolean allowed) {
        try {
            int strength = Settings.OLED_VIDEO_EDGE_STRENGTH.get();
            boolean on = allowed && strength > 0;
            int top = on ? Settings.OLED_VIDEO_EDGE_TOP.get() : 0;
            int bottom = on ? Settings.OLED_VIDEO_EDGE_BOTTOM.get() : 0;
            int shape = Settings.OLED_VIDEO_EDGE_SHAPE.get();
            int topShift = Settings.OLED_VIDEO_EDGE_TOP_OFFSET.get();
            int bottomShift = Settings.OLED_VIDEO_EDGE_BOTTOM_OFFSET.get();
            int rgb = parseColor(Settings.OLED_VIDEO_EDGE_COLOR.get());
            if (top <= 0 && bottom <= 0 && PUT.isEmpty()) return;
            for (View player : VideoOverlayHider.viewsNamed(activity, PLAYER_VIEW)) {
                Drawable ours = PUT.get(player);
                if (top <= 0 && bottom <= 0) {
                    if (ours != null && player.getForeground() == ours) player.setForeground(null);
                    PUT.remove(player);
                    continue;
                }
                Drawable current = player.getForeground();
                if (current != null && current != ours) continue;
                if (ours instanceof EdgeDrawable) {
                    ((EdgeDrawable) ours).set(top, bottom, strength, shape, rgb, topShift, bottomShift);
                } else {
                    EdgeDrawable edge = new EdgeDrawable(player);
                    edge.set(top, bottom, strength, shape, rgb, topShift, bottomShift);
                    player.setForeground(edge);
                    PUT.put(player, edge);
                }
            }
            if (top <= 0 && bottom <= 0) PUT.clear();
        } catch (Throwable ex) {
            Logger.printException(() -> "Could not set the video edges", ex);
        }
    }

    /** Six hex digits as a colour; anything else is black. */
    static int parseColor(String text) {
        try {
            return Integer.parseInt(text.trim().replace("#", ""), 16) & 0xFFFFFF;
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /**
     * From the edge inwards: the colour at its set strength fading to nothing, along the chosen curve.
     *
     * <p>Many small steps, and for the smooth curve one that is flat at both ends (smootherstep): a
     * straight fade has a visible corner where it ends, and a dozen steps over a few hundred pixels
     * show as bands. Flat at both ends, the fade starts and ends without any line the eye can find.
     */
    private static int[] ramp(int rgb, int strength, int shape) {
        int steps = 64;
        int[] colors = new int[steps];
        for (int i = 0; i < steps; i++) {
            float t = i / (steps - 1f);
            float keep = shape == 2 ? 1f
                    : shape == 1 ? 1f - t * t * t * (t * (t * 6f - 15f) + 10f)
                    : 1f - t;
            colors[i] = (Math.round(255f * strength / 100f * keep) << 24) | rgb;
        }
        return colors;
    }

    /** The colour at the very top and bottom, fading to nothing over the set number of pixels. */
    private static final class EdgeDrawable extends Drawable {
        private final WeakReference<View> player;
        private WeakReference<View> surface = new WeakReference<>(null);
        private GradientDrawable topFade;
        private GradientDrawable bottomFade;
        private int top;
        private int bottom;
        private int strength = -1;
        private int shape = -1;
        private int rgb = -1;
        private int topShift;
        private int bottomShift;
        private final android.graphics.Paint solid = new android.graphics.Paint();

        EdgeDrawable(View playerView) {
            player = new WeakReference<>(playerView);
        }

        /** The video's own surface inside the player view, which is smaller than the view when the picture is letterboxed. */
        private View surfaceView() {
            View cached = surface.get();
            if (cached != null && cached.isAttachedToWindow() && cached.getWidth() > 0) return cached;
            View root = player.get();
            View found = root == null ? null : findSurface(root);
            surface = new WeakReference<>(found);
            return found;
        }

        private static View findSurface(View view) {
            if (view instanceof SurfaceView || view instanceof TextureView) return view;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int index = 0; index < group.getChildCount(); index++) {
                    View found = findSurface(group.getChildAt(index));
                    if (found != null) return found;
                }
            }
            return null;
        }

        void set(int topPx, int bottomPx, int newStrength, int newShape, int newRgb, int newTopShift, int newBottomShift) {
            if (topPx == top && bottomPx == bottom && newStrength == strength && newShape == shape && newRgb == rgb
                    && newTopShift == topShift && newBottomShift == bottomShift) return;
            topShift = newTopShift;
            bottomShift = newBottomShift;
            solid.setColor((Math.round(255f * newStrength / 100f) << 24) | newRgb);
            top = topPx;
            bottom = bottomPx;
            strength = newStrength;
            shape = newShape;
            rgb = newRgb;
            int[] colors = ramp(rgb, strength, shape);
            topFade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
            bottomFade = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, colors);
            // Dithered, so a long soft fade over dark pixels does not show steps of one level each.
            topFade.setDither(true);
            bottomFade.setDither(true);
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            if (topFade == null) return;
            // The fade sits on the edges of the picture itself, not of the whole view around it.
            int left = 0;
            int upper = 0;
            int right = getBounds().width();
            int lower = getBounds().height();
            View video = surfaceView();
            View root = player.get();
            if (video != null && root != null && video.getWidth() > 0 && video.getHeight() > 0) {
                int[] at = new int[2];
                int[] base = new int[2];
                video.getLocationInWindow(at);
                root.getLocationInWindow(base);
                left = Math.max(0, at[0] - base[0]);
                upper = Math.max(0, at[1] - base[1]);
                right = Math.min(right, at[0] - base[0] + video.getWidth());
                lower = Math.min(lower, at[1] - base[1] + video.getHeight());
            }
            if (right <= left || lower <= upper) return;
            // The edges can be moved: inwards they leave a solid band up to the fade, outwards they reach past the picture.
            int fadeTop = upper + topShift;
            int fadeBottom = lower - bottomShift;
            if (top > 0) {
                if (topShift > 0) canvas.drawRect(left, upper, right, Math.min(fadeTop, lower), solid);
                topFade.setBounds(left, fadeTop, right, Math.min(fadeTop + top, lower));
                topFade.draw(canvas);
            }
            if (bottom > 0) {
                if (bottomShift > 0) canvas.drawRect(left, Math.max(fadeBottom, upper), right, lower, solid);
                bottomFade.setBounds(left, Math.max(fadeBottom - bottom, upper), right, fadeBottom);
                bottomFade.draw(canvas);
            }
        }

        @Override public void setAlpha(int alpha) {
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
