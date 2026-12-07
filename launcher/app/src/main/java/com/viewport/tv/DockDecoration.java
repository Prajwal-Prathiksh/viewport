package com.viewport.tv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** Draws the tvOS style lighter band behind the first (dock) row and adds a gap below it. */
public class DockDecoration extends RecyclerView.ItemDecoration {

    private final int dockSize;
    private final float density;
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** appearance Night: the band's smoky glass over its fill (clear by day). */
    private final Paint smoke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int bandAlpha = 255, edgeDay;
    private final RectF rect = new RectF();

    /** Extra band below the tiles for their names (always_show_names), in px. */
    private final float namesRoom;
    /** Light glass like the top bar's pills (config.xml dock_glass): a white tint that fades downwards. */
    private final boolean lightGlass;
    /** Padding all round the tiles equal to the gap between them (config.xml dock_even_padding). */
    private final boolean evenPadding;
    /** The band's top and bottom the glass gradient was made for; it is remade when they move. */
    private float shaderTop = Float.NaN, shaderBottom = Float.NaN;
    /** Draw the band and its edge (config.xml dock_band); false leaves the tiles floating on the wallpaper. */
    private final boolean bandVisible;
    /** single_row: the tiles after the dock share its row, so they take the same offsets to stay level with it. */
    private final boolean singleRow;
    /** dock_band_all: in a single row, the band runs behind every app instead of the dock apps only. */
    private final boolean bandAll;
    /** dock_buttons (DockButtons): px the band reaches past the last dock tile to hold the round buttons. */
    private float extraEnd;

    /** liquid_glass: the band drawn as clear glass (LiquidGlass) instead of the dark fill and its 1dp edge. */
    private LiquidGlass liquid;

    void setLiquid(LiquidGlass l) {
        liquid = l;
    }

    LiquidGlass liquid() {
        return liquid;
    }

    // ---- liquid_glass: the band as its own layer ----------------------------------------------------------------------

    /**
     * The glass drawn in a view of its own just behind the grid, cached as a GPU layer: drawn in the grid it was
     * replayed (a dozen shaded strokes across the screen) on every frame of every focus move, scroll and tile zoom;
     * as a layer it is one textured quad, redrawn only when its size, Night or the picture behind changes.
     */
    private Layer layer;

    /** Puts the band's glass in {@code wrapper} (the grid's parent), behind the grid, and keeps it placed. */
    void useLayer(RecyclerView grid, android.widget.FrameLayout wrapper) {
        if (liquid == null || !bandVisible || layer != null) return;
        layer = new Layer(grid.getContext(), liquid, density);
        wrapper.addView(layer, 0, new android.widget.FrameLayout.LayoutParams(1, 1));
        // Before each frame, after the animations have moved the tiles: no frame draws the layer in an old place.
        grid.getViewTreeObserver().addOnPreDrawListener(() -> {
            placeLayer(grid);
            return true;
        });
    }

    /** A redraw of the layer after the glass changed (Night, the picture behind). */
    void invalidateGlass() {
        if (layer != null) layer.invalidate();
    }

    private void placeLayer(RecyclerView grid) {
        float radius = bandVisible ? bandRect(grid) : Float.NaN;
        if (Float.isNaN(radius) || !grid.isShown()) {
            if (layer.getVisibility() != View.INVISIBLE) layer.setVisibility(View.INVISIBLE);
            return;
        }
        drawn.set(rect);
        drawnRadius = radius;
        layer.place(rect, radius, grid.getTranslationX(), grid.getTranslationY());
        if (layer.getVisibility() != View.VISIBLE) layer.setVisibility(View.VISIBLE);
    }

    private static final class Layer extends View {
        private final LiquidGlass glass;
        /** Room around the band for the glass's soft lift ring. */
        private final int pad;
        private final RectF r = new RectF();
        private float radius;

        Layer(android.content.Context ctx, LiquidGlass glass, float density) {
            super(ctx);
            this.glass = glass;
            glass.setHost(this);
            pad = Math.round(8 * density);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setFocusable(false);
        }

        /** Sizes the layer to the band (a relayout and a redraw only when that changes) and moves it there. */
        void place(RectF band, float radius, float dx, float dy) {
            int w = Math.round(band.width()) + 2 * pad, h = Math.round(band.height()) + 2 * pad;
            android.view.ViewGroup.LayoutParams lp = getLayoutParams();
            if (lp.width != w || lp.height != h) {
                lp.width = w;
                lp.height = h;
                setLayoutParams(lp);
            }
            if (radius != this.radius) {
                this.radius = radius;
                invalidate();
            }
            float x = band.left - pad + dx, y = band.top - pad + dy;
            // A refracting band shows the picture behind its new place: redraw the cached layer once it has moved.
            if (glass.refracting() && (Math.abs(getTranslationX() - x) > 0.5f || Math.abs(getTranslationY() - y) > 0.5f)) {
                invalidate();
            }
            if (getTranslationX() != x) setTranslationX(x);
            if (getTranslationY() != y) setTranslationY(y);
        }

        @Override
        protected void onDraw(Canvas c) {
            r.set(pad, pad, getWidth() - pad, getHeight() - pad);
            if (r.width() > 0 && r.height() > 0) glass.draw(c, r, radius);
        }
    }

    /** The band as last drawn, in the grid's coordinates (empty before the first draw). */
    private final RectF drawn = new RectF();

    RectF drawnBand() {
        return drawn;
    }

    /** The band's corner radius as last drawn. */
    private float drawnRadius;

    float drawnRadius() {
        return drawnRadius;
    }

    void setExtraEnd(float px) {
        extraEnd = px;
    }

    /**
     * @param translucent the cinematic shelf's band: the artwork and the glow show through it.
     * @param names       the dock tiles show their names, so the band reaches down over them.
     * @param opacity     the plain band's opacity in percent (dock_opacity), so a wallpaper can show through it.
     * @param lightGlass  a light frosted band like the pills, for a sky or wallpaper behind it.
     * @param evenPadding the band's padding is the gap between the tiles on all four sides (dock_even_padding).
     * @param bandVisible false skips the band and its edge, so the tiles float on the wallpaper (dock_band).
     * @param singleRow   every app sits in the dock's row (single_row); the band covers the dock apps only, unless bandAll.
     * @param bandAll     with singleRow, the band runs behind every app in the row (dock_band_all).
     */
    DockDecoration(int dockSize, float density, boolean translucent, boolean names, int opacity, boolean lightGlass,
                   boolean evenPadding, boolean bandVisible, boolean singleRow, boolean bandAll) {
        this.dockSize = dockSize;
        this.singleRow = singleRow;
        this.bandAll = singleRow && bandAll;
        this.density = density;
        this.namesRoom = names ? 22 * density : 0;
        this.lightGlass = lightGlass;
        this.evenPadding = evenPadding;
        this.bandVisible = bandVisible;
        band.setColor(translucent ? 0x8C121014 : (Math.round(opacity * 2.55f) << 24) | 0x141416);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(density);
        edge.setColor(lightGlass ? 0x38FFFFFF : translucent ? 0x26FFFFFF : 0x1FFFFFFF);
        bandAlpha = band.getAlpha();
        edgeDay = edge.getColor();
    }

    /** appearance: the band at the palette's glass (dimmer, smoky, a faint amber rim by night). */
    void setLook(Look look) {
        // Night glass: the white frost mostly gone, a deep brown-black smoke over it, a faint amber edge.
        band.setAlpha(Math.round(bandAlpha * (1f - 0.65f * look.night)));
        smoke.setColor(look.smoke);
        edge.setColor(Look.mix(edgeDay, 0x1FFFB070, look.night));
        if (liquid != null) liquid.setNight(look.night);
    }

    /** Concentric corners: the band's radius is the tiles' radius plus the band's padding around them. */
    static float radiusPx(float tileRadiusPx, float paddingPx) {
        return tileRadiusPx + paddingPx;
    }

    /**
     * The band's padding on every side for dock_even_padding: the gap between two dock tiles (a cell minus its tile, as
     * AppAdapter.tileWidthPx lays them out), capped by the room the grid leaves at its edges.
     */
    static float evenPaddingPx(int innerWidthPx, int columns, int tileWidthPx, float roomPx) {
        float gap = columns > 0 ? innerWidthPx / (float) columns - tileWidthPx : 0f;
        return Math.max(0f, Math.min(gap, roomPx));
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        int pos = parent.getChildAdapterPosition(view);
        if (pos >= 0 && (singleRow || pos < dockSize)) {
            outRect.top = (int) (6 * density);
            outRect.bottom = (int) (12 * density);
        }
    }

    /**
     * The top of the dock's glass band in {@code parent}'s coordinates, or NaN when no dock tile is laid out; the
     * dock buttons' menus rise from just above it so they never cover the band.
     */
    float bandTop(RecyclerView parent) {
        return Float.isNaN(bandRect(parent)) ? Float.NaN : rect.top;
    }

    /** Works out the band over the dock tiles into {@code rect}; returns its corner radius, or NaN when there is none. */
    private float bandRect(RecyclerView parent) {
        boolean any = false;
        int cardWidth = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int pos = parent.getChildAdapterPosition(child);
            if (pos < 0 || (!bandAll && pos >= dockSize)) continue;
            RecyclerView.ViewHolder vh = parent.getChildViewHolder(child);
            View card = vh instanceof AppAdapter.Holder ? ((AppAdapter.Holder) vh).card : child.findViewById(R.id.card);
            if (card == null) continue;
            float l = child.getLeft() + card.getLeft();
            float t = child.getTop() + card.getTop() + child.getTranslationY();
            float r = l + card.getWidth();
            float b = t + card.getHeight();
            cardWidth = card.getWidth();
            if (!any) {
                rect.set(l, t, r, b);
                any = true;
            } else {
                rect.union(l, t, r, b);
            }
        }
        if (!any) return Float.NaN;
        rect.right += extraEnd;
        float pad = 14 * density;
        // The band can only draw inside the grid, and the first and last dock tiles sit 12dp in from its
        // edges: a full 14dp at the sides sliced the rounded ends flat (#454). Keep the sides, with the
        // 1dp edge line, inside the grid; the top and bottom have room.
        // 22dp at the sides (the grid's 10dp padding makes room): a focused first or last tile grows about 7dp
        // outwards and still keeps about the band's top margin from its rounded end.
        float sidePad = 22 * density;
        float side = Math.max(0f, Math.min(sidePad, Math.min(rect.left, parent.getWidth() - rect.right) - density));
        float radius = AppAdapter.cornerRadius(cardWidth, density);
        if (evenPadding) {
            // The same padding on all four sides, so the band's corners are concentric with the tiles' everywhere.
            int inner = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
            // A single row's tiles can run off the screen, so only its top limits the padding; its ends are clamped below.
            float room = (singleRow ? rect.top : Math.min(rect.top, Math.min(rect.left, parent.getWidth() - rect.right))) - density;
            float even = evenPaddingPx(inner, dockSize, cardWidth, room);
            rect.inset(-even, -even);
            radius = radiusPx(radius, even);
        } else {
            // dock_even_padding off: the band as before, with its fixed 26 dp corners.
            rect.inset(singleRow ? -sidePad : -side, -pad);
            radius = 26 * density;
        }
        if (singleRow) {
            // Tiles past the screen's edge: the band stops at the grid's edge with its rounded end instead of being
            // sliced square there.
            rect.left = Math.max(rect.left, density);
            rect.right = Math.min(rect.right, parent.getWidth() - density);
        }
        rect.bottom += namesRoom;
        return radius;
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (!bandVisible) return;
        if (layer != null) return;   // the glass layer behind the grid draws the band (placeLayer)
        float radius = bandRect(parent);
        if (Float.isNaN(radius)) return;
        if (lightGlass && (rect.top != shaderTop || rect.bottom != shaderBottom)) {
            // The pills' glass (pill_bg: white, 18% fading to 8%), a little fainter over this much larger area.
            band.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, 0x24FFFFFF, 0x0DFFFFFF,
                    Shader.TileMode.CLAMP));
            shaderTop = rect.top;
            shaderBottom = rect.bottom;
        }
        if (liquid != null) {
            // Clear glass in place of the band: it lifts the wallpaper rather than darkening it, as iOS's dock.
            drawn.set(rect);
            drawnRadius = radius;
            liquid.draw(c, rect, radius);
            return;
        }
        c.drawRoundRect(rect, radius, radius, band);
        if ((smoke.getColor() >>> 24) != 0) c.drawRoundRect(rect, radius, radius, smoke);
        c.drawRoundRect(rect, radius, radius, edge);
    }
}
