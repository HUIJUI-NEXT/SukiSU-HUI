package com.tungsten.fcl.ui.main.hex;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * 「网络基线」迷你折线图：纯 Canvas 自绘，无第三方依赖。
 *
 * <p>显示最近 {@link #MAX_SAMPLES} 次基线平均 RTT（毫秒）。数据由弹窗保存在内存里，
 * 每次测完基线调 {@link #setSamples(int[])} 推进一个点；列表顺序即时间顺序（旧 → 新）。</p>
 *
 * <p>绘制内容：底边坐标轴、#7C5CFF → #22D3EE 渐变折线、折线端点、y 轴最大/最小值文字；
 * 没有数据时居中画一行灰字「暂无延迟记录」。视图高度建议 56dp。</p>
 */
public class LatencyHistoryView extends View {

    /** 最多展示最近 20 个点。 */
    public static final int MAX_SAMPLES = 20;

    private static final int COLOR_LINE_START = 0xFF7C5CFF;
    private static final int COLOR_LINE_END = 0xFF22D3EE;
    private static final int COLOR_POINT = 0xFF22D3EE;
    private static final int COLOR_AXIS = 0x33FFFFFF;
    private static final int COLOR_LABEL = 0x66FFFFFF;
    private static final int COLOR_EMPTY = 0x66FFFFFF;

    private static final String EMPTY_TEXT = "暂无延迟记录";

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();

    /** 时间顺序（旧 → 新），最多 {@link #MAX_SAMPLES} 个，全部 ≥0。 */
    private int[] samples = new int[0];
    private int plotLeft;
    private int plotTop;
    private int plotRight;
    private int plotBottom;
    private int axisY;

    public LatencyHistoryView(Context context) {
        this(context, null);
    }

    public LatencyHistoryView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LatencyHistoryView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2f));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setColor(COLOR_POINT);

        axisPaint.setStyle(Paint.Style.STROKE);
        axisPaint.setStrokeWidth(dp(1f));
        axisPaint.setColor(COLOR_AXIS);

        labelPaint.setTextSize(sp(10f));
        labelPaint.setColor(COLOR_LABEL);

        emptyPaint.setTextSize(sp(11f));
        emptyPaint.setColor(COLOR_EMPTY);
        emptyPaint.setTextAlign(Paint.Align.CENTER);
    }

    /**
     * 替换数据（时间顺序，旧 → 新）。null / 负值会被忽略，只保留最后 {@link #MAX_SAMPLES} 个。
     */
    public void setSamples(int[] data) {
        int[] next = new int[0];
        if (data != null && data.length > 0) {
            int start = Math.max(0, data.length - MAX_SAMPLES);
            int count = data.length - start;
            int[] out = new int[count];
            int written = 0;
            for (int i = start; i < data.length; i++) {
                if (data[i] < 0) {
                    continue;
                }
                out[written++] = data[i];
            }
            if (written > 0) {
                next = new int[written];
                System.arraycopy(out, 0, next, 0, written);
            }
        }
        samples = next;
        invalidate();
    }

    /** 当前展示的数据副本。 */
    public int[] getSamples() {
        int[] copy = new int[samples.length];
        System.arraycopy(samples, 0, copy, 0, samples.length);
        return copy;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        int labelWidth = (int) Math.max(
                labelPaint.measureText("999ms"),
                labelPaint.measureText("0ms")) + (int) (4f * density);
        int paddingRight = (int) (6f * density);
        int paddingTop = (int) (3f * density);

        int labelX = (int) (3f * density);
        plotLeft = Math.min(labelX + labelWidth, width / 3);
        plotTop = paddingTop;
        plotRight = Math.max(plotLeft + 1, width - paddingRight);
        axisY = height - (int) (2f * density);
        plotBottom = Math.max(plotTop + 1, axisY - (int) (3f * density));

        // 底边坐标轴
        canvas.drawLine(plotLeft, axisY, plotRight, axisY, axisPaint);

        if (samples.length == 0) {
            float centerY = (plotTop + axisY) / 2f - (emptyPaint.descent() + emptyPaint.ascent()) / 2f;
            canvas.drawText(EMPTY_TEXT, width / 2f, centerY, emptyPaint);
            return;
        }

        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int sample : samples) {
            min = Math.min(min, sample);
            max = Math.max(max, sample);
        }
        if (max <= min) {
            // 单点或全等：上下各撑开一点，避免除零和贴边
            int pad = Math.max(1, (int) Math.round(max * 0.1));
            min = Math.max(0, min - pad);
            max = max + pad;
        }
        if (max <= min) {
            max = min + 1;
        }

        // y 轴最大 / 最小文字
        float labelBaseline = plotTop + labelPaint.getTextSize();
        canvas.drawText(max + "ms", labelX, labelBaseline, labelPaint);
        canvas.drawText(min + "ms", labelX, axisY - (int) (1f * density), labelPaint);

        float plotWidth = plotRight - plotLeft;
        float plotHeight = plotBottom - plotTop;
        int count = samples.length;

        linePath.reset();
        float[] xs = new float[count];
        float[] ys = new float[count];
        for (int i = 0; i < count; i++) {
            float ratio = count == 1 ? 0.5f : (float) i / (float) (count - 1);
            xs[i] = plotLeft + plotWidth * ratio;
            float valueRatio = (float) (samples[i] - min) / (float) (max - min);
            ys[i] = plotBottom - plotHeight * valueRatio;
            if (i == 0) {
                linePath.moveTo(xs[i], ys[i]);
            } else {
                linePath.lineTo(xs[i], ys[i]);
            }
        }

        linePaint.setShader(new LinearGradient(
                plotLeft, 0f, plotRight, 0f, COLOR_LINE_START, COLOR_LINE_END, Shader.TileMode.CLAMP));
        canvas.drawPath(linePath, linePaint);
        linePaint.setShader(null);

        for (int i = 0; i < count; i++) {
            canvas.drawCircle(xs[i], ys[i], dp(2.2f), pointPaint);
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
