package org.lineageos.glimpse.ui.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.OvershootInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * bitDroid Bloom tab bar (the bitMessages slider, in Material You). A floating tonal bar in your
 * wallpaper colors with a pill on the selected tab. Drag along it and the pill follows your
 * finger, its edge rippling like a Bloom cookie, then settles on the nearest tab. Only the
 * selected tab shows its label. It drives the app's own (hidden) bottom navigation, so the app
 * keeps working exactly as before.
 */
public class BloomTabBar extends View {

    public interface OnTabSelected { void onTabSelected(int itemId); }

    private static class Tab {
        final int id; final Drawable icon; final String label;
        float labelFrac;
        Tab(int id, Drawable icon, String label) { this.id = id; this.icon = icon; this.label = label; }
    }

    private final List<Tab> tabs = new ArrayList<>();
    private OnTabSelected listener;
    private int selected;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pillPath = new Path();
    private final RectF bar = new RectF();
    private int inkColor, onPillColor;

    private float pillX;            // left edge of the pill, in bar coordinates
    private float wave;             // 0 = calm, > 0 while dragging
    private float phase;
    private boolean dragging;
    private float downX, dragStartPill;
    private final int slop;
    private ValueAnimator slide, waveAnim, labelAnim;
    private final ValueAnimator ripple;

    public BloomTabBar(Context c) { this(c, null); }

    public BloomTabBar(Context c, AttributeSet a) {
        super(c, a);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int barColor = color(c, night ? android.R.color.system_neutral2_800 : android.R.color.system_neutral2_100, night ? 0xFF2E2842 : 0xFFEDE7F6);
        int pill = color(c, night ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600, 0xFFCBC2EB);
        onPillColor = color(c, night ? android.R.color.system_accent1_900 : android.R.color.system_accent1_0, 0xFF241C4A);
        inkColor = color(c, night ? android.R.color.system_neutral2_100 : android.R.color.system_neutral2_700, 0xFFE8E0FF);
        barPaint.setColor(barColor);
        pillPaint.setColor(pill);
        textPaint.setColor(onPillColor);
        textPaint.setTextSize(sp(14));
        textPaint.setFakeBoldText(true);
        shadowPaint.setColor(0x00000000);
        shadowPaint.setShadowLayer(dp(10), 0, dp(3), 0x55000000);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // the soft shadow needs it; the bar is small
        ripple = ValueAnimator.ofFloat(0f, (float) (2 * Math.PI));
        ripple.setDuration(900);
        ripple.setRepeatCount(ValueAnimator.INFINITE);
        ripple.setInterpolator(null);
        ripple.addUpdateListener(v -> { phase = (float) v.getAnimatedValue(); invalidate(); });
        setHapticFeedbackEnabled(true);
    }

    private static int color(Context c, int res, int fallback) {
        try { return c.getColor(res); } catch (Exception e) { return fallback; }
    }

    private float dp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }

    /** Fill the bar from a navigation menu and the item that is checked. */
    public void setMenu(Menu menu, OnTabSelected l) {
        tabs.clear();
        selected = 0;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem it = menu.getItem(i);
            if (!it.isVisible()) continue;
            Drawable d = it.getIcon() != null ? it.getIcon().mutate() : null;
            Tab t = new Tab(it.getItemId(), d, String.valueOf(it.getTitle()));
            if (it.isChecked()) selected = tabs.size();
            tabs.add(t);
        }
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).labelFrac = i == selected ? 1f : 0f;
        listener = l;
        requestLayout();
        post(() -> { pillX = selected * tabW(); invalidate(); });
    }

    /** Move the pill to the tab with this id (when the app changes tab by itself). */
    public void setSelectedId(int id) {
        for (int i = 0; i < tabs.size(); i++) if (tabs.get(i).id == id) { select(i, false); return; }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int h = (int) (dp(66) + dp(12) + dp(6)) + getPaddingBottom();
        setMeasuredDimension(MeasureSpec.getSize(wSpec), h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        bar.set(dp(14), dp(6), w - dp(14), dp(6) + dp(66));
        pillX = selected * tabW();
    }

    private float inner() { return dp(7); }
    private float tabW() { return tabs.isEmpty() ? 1f : (bar.width() - 2 * inner()) / tabs.size(); }

    @Override
    protected void onDraw(Canvas c) {
        if (tabs.isEmpty()) return;
        float r = dp(30);
        c.drawRoundRect(bar, r, r, shadowPaint);
        c.drawRoundRect(bar, r, r, barPaint);
        float tw = tabW();
        float top = bar.top + inner(), bottom = bar.bottom - inner();
        // the pill (wavy while you drag)
        float left = bar.left + inner() + pillX;
        float cx = left + tw / 2f, cy = (top + bottom) / 2f;
        float s = 1f + wave * 0.8f;
        float hw = tw / 2f * s, hh = (bottom - top) / 2f * s;
        pillPath.reset();
        int steps = 120;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            double co = Math.cos(t), si = Math.sin(t);
            double rr = Math.pow(Math.pow(Math.abs(co), 4) + Math.pow(Math.abs(si), 4), -0.25);
            double w = 1.0 + wave * Math.cos(9 * t + phase);
            float x = (float) (cx + hw * co * rr * w);
            float y = (float) (cy + hh * si * rr * w);
            if (i == 0) pillPath.moveTo(x, y); else pillPath.lineTo(x, y);
        }
        pillPath.close();
        c.drawPath(pillPath, pillPaint);
        // icons and the selected label
        int hover = dragging ? Math.round(pillX / tw) : selected;
        float icon = dp(22), gap = dp(7);
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            float f = dragging ? (i == hover ? 1f : 0f) : t.labelFrac;
            float textW = textPaint.measureText(t.label) * f;
            float maxText = tw - icon - gap - dp(16);
            if (textW > maxText) textW = Math.max(0f, maxText);
            float total = icon + (textW > 0 ? gap + textW : 0);
            float x0 = bar.left + inner() + i * tw + (tw - total) / 2f;
            boolean on = f > 0.5f;
            if (t.icon != null) {
                t.icon.setTint(on ? onPillColor : inkColor);
                t.icon.setBounds((int) x0, (int) (cy - icon / 2), (int) (x0 + icon), (int) (cy + icon / 2));
                t.icon.draw(c);
            }
            if (textW > 0) {
                c.save();
                c.clipRect(x0 + icon + gap, top, x0 + icon + gap + textW, bottom);
                textPaint.setAlpha((int) (255 * f));
                c.drawText(t.label, x0 + icon + gap, cy - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint);
                c.restore();
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (tabs.isEmpty()) return false;
        float tw = tabW();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!bar.contains(e.getX(), e.getY())) return false;
                downX = e.getX(); dragStartPill = pillX; dragging = false;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(e.getX() - downX) > slop) { dragging = true; setWave(0.07f); ripple.start(); }
                if (dragging) {
                    if (slide != null) slide.cancel();
                    pillX = Math.max(0f, Math.min(tw * (tabs.size() - 1), dragStartPill + e.getX() - downX));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    dragging = false; setWave(0f); ripple.cancel();
                    select(Math.round(pillX / tw), true);
                } else {
                    int i = (int) ((e.getX() - bar.left - inner()) / tw);
                    select(Math.max(0, Math.min(tabs.size() - 1, i)), true);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) { dragging = false; setWave(0f); ripple.cancel(); select(selected, false); }
                return true;
        }
        return false;
    }

    private void setWave(float target) {
        if (waveAnim != null) waveAnim.cancel();
        waveAnim = ValueAnimator.ofFloat(wave, target);
        waveAnim.setDuration(260);
        waveAnim.setInterpolator(new OvershootInterpolator(2f));
        waveAnim.addUpdateListener(v -> { wave = Math.max(0f, (float) v.getAnimatedValue()); invalidate(); });
        waveAnim.start();
    }

    private void select(int i, boolean fromUser) {
        int prev = selected;
        selected = i;
        if (slide != null) slide.cancel();
        slide = ValueAnimator.ofFloat(pillX, i * tabW());
        slide.setDuration(420);
        slide.setInterpolator(new OvershootInterpolator(1.1f));
        slide.addUpdateListener(v -> { pillX = (float) v.getAnimatedValue(); invalidate(); });
        slide.start();
        if (labelAnim != null) labelAnim.cancel();
        final float[] start = new float[tabs.size()];
        for (int k = 0; k < tabs.size(); k++) start[k] = tabs.get(k).labelFrac;
        labelAnim = ValueAnimator.ofFloat(0f, 1f);
        labelAnim.setDuration(300);
        labelAnim.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            for (int k = 0; k < tabs.size(); k++) {
                float target = k == selected ? 1f : 0f;
                tabs.get(k).labelFrac = start[k] + (target - start[k]) * f;
            }
            invalidate();
        });
        labelAnim.start();
        if (fromUser && i != prev) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (listener != null) listener.onTabSelected(tabs.get(i).id);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        ripple.cancel();
        super.onDetachedFromWindow();
    }
}
