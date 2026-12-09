package com.tungsten.fcl.ui.main.hex;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.tungsten.fcl.R;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;

import java.util.ArrayList;
import java.util.List;

/**
 * HCL Pro's static, resolution-independent hex backdrop.
 * Geometry is rebuilt only when the view size changes; colours follow theme changes. There is no
 * frame loop, hardware-layer allocation, or per-frame Path/Shader creation.
 */
public class HexBackgroundView extends View {
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Path> cells = new ArrayList<>();
    private final List<Path> highlights = new ArrayList<>();
    private int cachedAccent;
    private int cachedTeal;
    private int cachedGlow;
    private int shaderWidth = -1;
    private int shaderHeight = -1;
    private Context paletteContext;

    public HexBackgroundView(Context context) {
        this(context, null);
    }

    public HexBackgroundView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public HexBackgroundView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(getResources().getDisplayMetrics().density * 0.75f);
        linePaint.setAlpha(24);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(getContext().getColor(R.color.hcl_home_grid_fill));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // MainActivity handles uiMode without recreation, including size-preserving changes.
        ThemeEngine.getInstance().registerEvent(this, this::refreshPalette);
    }

    @Override
    protected void onDetachedFromWindow() {
        ThemeEngine.getInstance().unregisterEvent(this);
        super.onDetachedFromWindow();
    }

    private void refreshPalette() {
        Configuration palette = new Configuration(getResources().getConfiguration());
        palette.uiMode = (palette.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (ThemeEngine.isNightMode(getContext())
                ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        paletteContext = getContext().createConfigurationContext(palette);
        fillPaint.setColor(paletteContext.getColor(R.color.hcl_home_grid_fill));
        updateShaders(getWidth(), getHeight());
        invalidate();
    }

    private void updateShaders(int width, int height) {
        if (width <= 0 || height <= 0) return;
        Context colors = paletteContext == null ? getContext() : paletteContext;
        int accent = colors.getColor(R.color.hcl_home_accent);
        int teal = colors.getColor(R.color.hcl_home_teal);
        int glow = colors.getColor(R.color.hcl_home_glow);
        if (shaderWidth == width && shaderHeight == height && cachedAccent == accent
                && cachedTeal == teal && cachedGlow == glow) return;
        shaderWidth = width;
        shaderHeight = height;
        cachedAccent = accent;
        cachedTeal = teal;
        cachedGlow = glow;
        glowPaint.setShader(new RadialGradient(width * 0.34f, height * 0.06f,
                Math.max(width, height) * 0.8f,
                new int[]{glow, 0x00000000}, null, Shader.TileMode.CLAMP));
        linePaint.setShader(new LinearGradient(0, 0, width, height,
                accent, teal, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        cells.clear();
        highlights.clear();
        if (width <= 0 || height <= 0) return;
        updateShaders(width, height);
        float radius = getResources().getDisplayMetrics().density * 56f;
        float stepX = radius * 1.7320508f;
        float stepY = radius * 1.5f;
        int row = 0;
        for (float cy = -radius; cy < height + radius; cy += stepY, row++) {
            int column = 0;
            float offset = row % 2 == 0 ? 0f : stepX * 0.5f;
            for (float cx = -radius + offset; cx < width + radius; cx += stepX, column++) {
                Path cell = new Path();
                for (int corner = 0; corner < 6; corner++) {
                    double angle = Math.PI / 3 * corner - Math.PI / 2;
                    float x = cx + (float) Math.cos(angle) * radius;
                    float y = cy + (float) Math.sin(angle) * radius;
                    if (corner == 0) cell.moveTo(x, y);
                    else cell.lineTo(x, y);
                }
                cell.close();
                cells.add(cell);
                if ((row + column * 3) % 11 == 0) highlights.add(cell);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawRect(0, 0, getWidth(), getHeight(), glowPaint);
        for (Path path : highlights) canvas.drawPath(path, fillPaint);
        for (Path path : cells) canvas.drawPath(path, linePaint);
    }
}
