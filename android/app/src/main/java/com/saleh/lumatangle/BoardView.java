package com.saleh.lumatangle;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.saleh.lumatangle.core.BoardEngine;
import com.saleh.lumatangle.core.BoardEngine.Kind;
import com.saleh.lumatangle.core.BoardEngine.Level;
import com.saleh.lumatangle.core.BoardEngine.Segment;
import com.saleh.lumatangle.core.BoardEngine.Tile;
import com.saleh.lumatangle.core.BoardEngine.Trace;

import java.util.ArrayList;
import java.util.List;

/** A real native Button for every cell; drawing is decorative, semantics are native. */
public final class BoardView extends LinearLayout {
    public interface Listener { void onTurn(int index); }
    private final HorizontalScrollView horizontal;
    private final LinearLayout centering;
    private final GridLayout grid;
    private final TextView overflowNote;
    private final List<CellButton> cells = new ArrayList<>();
    private Level level;
    private int[] rotations;
    private Trace trace;
    private boolean brighter;
    private boolean aurora;
    private int hintIndex = -1;
    private int previousCellPixels;
    private Listener listener;
    private ScrollView viewportScroll;
    private int viewportHeight;
    private final OnLayoutChangeListener viewportLayoutListener =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> updateViewportHeight();

    public BoardView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setClipChildren(false);
        horizontal = new HorizontalScrollView(context);
        horizontal.setFillViewport(true);
        horizontal.setClipToPadding(false);
        horizontal.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        horizontal.setHorizontalScrollBarEnabled(false);
        horizontal.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        centering = new LinearLayout(context);
        centering.setGravity(Gravity.CENTER_HORIZONTAL);
        centering.setOrientation(HORIZONTAL);
        grid = new GridLayout(context);
        grid.setUseDefaultMargins(false);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        grid.setPadding(dp(7), dp(7), dp(7), dp(7));
        grid.setBackground(LumaArt.panel(context, LumaArt.NIGHT, LumaArt.BORDER, 21));
        grid.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        centering.addView(grid, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        horizontal.addView(centering, new HorizontalScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(horizontal, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        overflowNote = new TextView(context);
        overflowNote.setText("The board is wider than this view. Swipe sideways, or move focus between cells.");
        overflowNote.setTextColor(LumaArt.MUTED);
        overflowNote.setTextSize(13);
        overflowNote.setPadding(dp(5), dp(10), dp(5), 0);
        overflowNote.setVisibility(GONE);
        addView(overflowNote, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void setListener(Listener listener) { this.listener = listener; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ViewParent ancestor = getParent();
        while (ancestor != null && !(ancestor instanceof ScrollView)) ancestor = ancestor.getParent();
        if (ancestor instanceof ScrollView) {
            viewportScroll = (ScrollView) ancestor;
            viewportScroll.addOnLayoutChangeListener(viewportLayoutListener);
            updateViewportHeight();
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (viewportScroll != null) viewportScroll.removeOnLayoutChangeListener(viewportLayoutListener);
        viewportScroll = null;
        viewportHeight = 0;
        super.onDetachedFromWindow();
    }

    private void updateViewportHeight() {
        if (viewportScroll == null) return;
        // The page already sits inside the root's system-bar/cutout insets.
        int height = viewportScroll.getHeight() - viewportScroll.getPaddingTop() - viewportScroll.getPaddingBottom();
        if (height <= 0 || height == viewportHeight) return;
        viewportHeight = height;
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) requestLayout();
    }

    public void setPuzzle(Level nextLevel, int[] nextRotations, Trace nextTrace,
                          boolean brighterPaths, boolean auroraFrame, int highlighted) {
        boolean rebuild = level == null || level.id != nextLevel.id || cells.size() != nextLevel.tiles.length;
        level = nextLevel;
        rotations = nextRotations.clone();
        trace = nextTrace;
        brighter = brighterPaths;
        aurora = auroraFrame;
        hintIndex = highlighted;
        if (rebuild) {
            grid.removeAllViews();
            cells.clear();
            grid.setColumnCount(level.size);
            grid.setRowCount(level.size);
            for (int index = 0; index < level.tiles.length; index++) {
                CellButton cell = new CellButton(getContext(), index);
                cells.add(cell);
                grid.addView(cell);
            }
            previousCellPixels = 0;
            requestLayout();
        }
        grid.setBackground(LumaArt.panel(getContext(), LumaArt.NIGHT,
                aurora ? LumaArt.LAVENDER : LumaArt.BORDER, 21));
        for (CellButton cell : cells) cell.refresh();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (level != null) {
            int viewport = Math.max(1, View.MeasureSpec.getSize(widthMeasureSpec));
            int gap = dp(5);
            int minimum = dp(48);
            int available = viewport - dp(14) - (level.size - 1) * gap;
            int cellSize = Math.max(minimum, Math.min(dp(76), available / level.size));
            if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                    && viewportHeight > 0) {
                int heightLimit = (viewportHeight - grid.getPaddingTop() - grid.getPaddingBottom()
                        - (level.size - 1) * gap) / level.size;
                // A short viewport still scrolls when fitting would make targets smaller than 48 dp.
                cellSize = Math.max(minimum, Math.min(cellSize, heightLimit));
            }
            if (cellSize != previousCellPixels) {
                previousCellPixels = cellSize;
                for (int index = 0; index < cells.size(); index++) {
                    GridLayout.LayoutParams params = new GridLayout.LayoutParams(
                            GridLayout.spec(index / level.size), GridLayout.spec(index % level.size));
                    params.width = cellSize;
                    params.height = cellSize;
                    params.setMargins(0, 0, index % level.size == level.size - 1 ? 0 : gap,
                            index / level.size == level.size - 1 ? 0 : gap);
                    cells.get(index).setLayoutParams(params);
                }
            }
            boolean overflow = level.size * cellSize + (level.size - 1) * gap + dp(14) > viewport;
            horizontal.setHorizontalScrollBarEnabled(overflow);
            overflowNote.setVisibility(overflow ? VISIBLE : GONE);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public int focusedCell() {
        for (CellButton cell : cells) {
            if (cell.isFocused() || cell.isAccessibilityFocused()) return cell.index;
        }
        return -1;
    }

    public void restoreCellFocus(int index) {
        if (index < 0 || index >= cells.size()) return;
        CellButton cell = cells.get(index);
        AccessibilityManager manager = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager != null && manager.isTouchExplorationEnabled()) {
            cell.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, Bundle.EMPTY);
        } else {
            cell.requestFocus();
        }
    }

    private int dp(float value) { return LumaArt.dp(getContext(), value); }

    private static String name(Kind kind) {
        switch (kind) {
            case SOURCE: return "light source";
            case GOAL: return "destination";
            case ELBOW: return "corner channel";
            case STRAIGHT: return "straight channel";
            case SPLITTER: return "branch channel";
            case CROSS: return "crossing, paths do not join";
            case TERMINAL: return "terminal channel";
            case WALL: default: return "empty space";
        }
    }

    private static String direction(int value) {
        switch (value) {
            case BoardEngine.NORTH: return "up";
            case BoardEngine.EAST: return "right";
            case BoardEngine.SOUTH: return "down";
            case BoardEngine.WEST: return "left";
            default: return "center";
        }
    }

    private String description(int index) {
        Tile tile = level.tiles[index];
        StringBuilder text = new StringBuilder("Row ").append(index / level.size + 1)
                .append(", column ").append(index % level.size + 1).append(", ").append(name(tile.kind));
        int[] ports = tile.ports(rotations[index]);
        if (ports.length != 0) {
            text.append(". Open ");
            for (int i = 0; i < ports.length; i++) {
                if (i > 0) text.append(i == ports.length - 1 ? " and " : ", ");
                text.append(direction(ports[i]));
            }
            text.append(". Orientation ").append(rotations[index] * 90).append(" degrees");
            text.append(trace.litCells.get(index) ? ". Lit" : ". Unlit");
        }
        if (tile.star) text.append(trace.collectedStars.get(index) ? ". Star collected" : ". Star not yet lit");
        if (tile.group != null) text.append(". Linked group ").append(tile.group).append(" turns together");
        if (tile.locked) text.append(". Locked");
        else if (!tile.isRotatable()) text.append(". Fixed");
        if (index == hintIndex) text.append(". Last hint");
        if (tile.isRotatable() && !trace.solved) text.append(". Activate to turn clockwise");
        if (trace.solved) text.append(". Puzzle complete");
        return text.toString();
    }

    private final class CellButton extends Button {
        private final int index;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        CellButton(Context context, int index) {
            super(context);
            this.index = index;
            setId(View.generateViewId());
            setText("");
            setPadding(0, 0, 0, 0);
            setMinimumWidth(dp(48));
            setMinimumHeight(dp(48));
            setMinWidth(dp(48));
            setMinHeight(dp(48));
            setBackgroundColor(Color.TRANSPARENT);
            setStateListAnimator(null);
            setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(view -> {
                if (level.tiles[index].isRotatable() && !trace.solved && listener != null) listener.onTurn(index);
            });
        }

        void refresh() {
            boolean canTurn = level.tiles[index].isRotatable() && !trace.solved;
            setClickable(canTurn);
            setContentDescription(description(index));
            setSelected(index == hintIndex);
            invalidate();
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            boolean canTurn = level.tiles[index].isRotatable() && !trace.solved;
            info.setClassName(canTurn ? Button.class.getName() : View.class.getName());
            info.setClickable(canTurn);
            info.setContentDescription(description(index));
            if (!canTurn) info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                    index / level.size, 1, index % level.size, 1, false, index == hintIndex));
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            // Button semantics/focus/keyboard behavior remain native; all artwork scales to bounds.
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
            float inset = dp(1.5f), radius = Math.min(w, h) * .19f;
            Tile tile = level.tiles[index];
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(isPressed() ? Color.rgb(37, 76, 83)
                    : tile.kind == Kind.WALL ? Color.rgb(11, 28, 38) : Color.rgb(21, 45, 57));
            canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(isFocused() || isAccessibilityFocused() || index == hintIndex ? 2 : 1));
            paint.setColor(isFocused() || isAccessibilityFocused() ? LumaArt.GOLD
                    : index == hintIndex ? LumaArt.LAVENDER : Color.rgb(48, 76, 89));
            canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, paint);

            if (tile.kind == Kind.WALL) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.rgb(52, 75, 86));
                canvas.drawCircle(cx, cy, dp(1.7f), paint);
                return;
            }
            int[] ports = tile.ports(rotations[index]);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(dp(4.5f));
            paint.setColor(Color.rgb(125, 164, 179));
            if (tile.kind == Kind.CROSS) {
                drawSegment(canvas, BoardEngine.NORTH, BoardEngine.SOUTH, w, h);
                drawSegment(canvas, BoardEngine.EAST, BoardEngine.WEST, w, h);
            } else {
                for (int port : ports) drawSegment(canvas, -1, port, w, h);
            }

            for (Segment segment : trace.segments) {
                if (segment.index != index) continue;
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.argb(brighter ? 70 : 40, 143, 239, 211));
                paint.setStrokeWidth(dp(brighter ? 13 : 10));
                drawSegment(canvas, segment.from, segment.to, w, h);
                paint.setColor(brighter ? Color.rgb(216, 255, 242) : LumaArt.TEAL);
                paint.setStrokeWidth(dp(brighter ? 5.6f : 4.6f));
                drawSegment(canvas, segment.from, segment.to, w, h);
            }
            if (tile.kind == Kind.SOURCE || tile.kind == Kind.GOAL || tile.kind == Kind.TERMINAL) {
                float circle = Math.min(w, h) * (tile.kind == Kind.TERMINAL ? .075f : .13f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(tile.kind == Kind.SOURCE ? LumaArt.TEAL : LumaArt.NIGHT);
                canvas.drawCircle(cx, cy, circle + dp(1.2f), paint);
                if (tile.kind != Kind.SOURCE) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(2));
                    paint.setColor(trace.litCells.get(index) ? LumaArt.TEAL : LumaArt.MUTED);
                    canvas.drawCircle(cx, cy, circle, paint);
                }
            }
            if (tile.kind == Kind.SPLITTER) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(trace.litCells.get(index) ? LumaArt.TEAL : LumaArt.MUTED);
                canvas.drawCircle(cx, cy, dp(3.2f), paint);
            }
            if (tile.star) {
                float sx = w * .76f, sy = h * .25f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(LumaArt.NIGHT);
                canvas.drawCircle(sx, sy, dp(7), paint);
                paint.setColor(trace.collectedStars.get(index) ? LumaArt.GOLD : Color.rgb(188, 174, 145));
                paint.setStyle(trace.collectedStars.get(index) ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.3f));
                LumaArt.star(canvas, paint, sx, sy, dp(5.7f));
            }
            if (tile.group != null) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(LumaArt.NIGHT);
                canvas.drawCircle(w * .23f, h * .23f, dp(6.7f), paint);
                paint.setColor(LumaArt.LAVENDER);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                paint.setTextSize(dp(9.4f));
                canvas.drawText(String.valueOf(tile.group), w * .23f, h * .23f + dp(3.4f), paint);
            }
            if (tile.locked) {
                float x = w * .77f, y = h * .77f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(LumaArt.NIGHT);
                canvas.drawCircle(x, y, dp(6.7f), paint);
                paint.setColor(LumaArt.MUTED);
                canvas.drawRoundRect(x - dp(3.2f), y - dp(.3f), x + dp(3.2f), y + dp(4), dp(.8f), dp(.8f), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.3f));
                canvas.drawArc(new RectF(x - dp(2.2f), y - dp(4.3f), x + dp(2.2f), y + dp(1.3f)), 180, 180, false, paint);
            }
        }

        private float x(int direction, float w) {
            return direction == BoardEngine.EAST ? w - dp(4) : direction == BoardEngine.WEST ? dp(4) : w / 2;
        }
        private float y(int direction, float h) {
            return direction == BoardEngine.SOUTH ? h - dp(4) : direction == BoardEngine.NORTH ? dp(4) : h / 2;
        }
        private void drawSegment(Canvas canvas, int from, int to, float w, float h) {
            path.reset();
            path.moveTo(x(from, w), y(from, h));
            boolean horizontalBridge = level.tiles[index].kind == Kind.CROSS
                    && ((from == BoardEngine.EAST && to == BoardEngine.WEST)
                    || (from == BoardEngine.WEST && to == BoardEngine.EAST));
            if (horizontalBridge) {
                float sign = from == BoardEngine.WEST ? 1 : -1;
                float r = dp(5);
                path.lineTo(w / 2 - sign * r, h / 2);
                path.quadTo(w / 2, h / 2 - r * 1.4f, w / 2 + sign * r, h / 2);
            } else if (from != -1 && to != -1) {
                path.lineTo(w / 2, h / 2);
            }
            path.lineTo(x(to, w), y(to, h));
            canvas.drawPath(path, paint);
        }
    }
}
