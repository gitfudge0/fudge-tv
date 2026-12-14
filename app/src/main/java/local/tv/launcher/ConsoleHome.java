package local.tv.launcher;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** The app rail selects one content source. Only the selected source owns a card row. */
@android.annotation.SuppressLint("ViewConstructor")
final class ConsoleHome extends FrameLayout {
  private static final String WATCH = "watch", DISCOVER = "discover", INPUTS = "inputs";
  private final NativeUi ui;
  private final NativeImages images;
  private final Consumer<NativeCard> activate;
  private final Consumer<String> selectApp;
  private final Runnable header;
  private final FrameLayout rail;
  private final RecyclerView cards;
  private final LinearLayoutManager layout;
  private final NativeCardAdapter adapter;
  private final ImageView art, previousArt;
  private final FrameLayout scenery;
  private final AnimatorSet drift = new AnimatorSet();
  private boolean active;
  private final TextView label, empty;
  private final List<String> keys = new ArrayList<>();
  private final List<View> frames = new ArrayList<>();
  private final List<ImageView> tiles = new ArrayList<>();
  private String selected = WATCH, displayed = "", lastWatch, backdrop = "";
  private boolean pending, released;
  private int pendingPosition;
  private List<NativeCard> programs = Collections.emptyList();
  private final Runnable changeSource = this::change;

  private void change() {
    selectApp.accept(selected);
  }

  ConsoleHome(
      NativeUi ui,
      NativeImages images,
      Consumer<NativeCard> activate,
      Consumer<String> selectApp,
      Runnable header) {
    super(ui.context);
    // The focus frames extend beyond the rail and each RecyclerView item.
    setClipChildren(false);
    this.ui = ui;
    this.images = images;
    this.activate = activate;
    this.selectApp = selectApp;
    this.header = header;
    setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.BL_TR, new int[] {0xff03091a, 0xff112e56, 0xff24759a}));
    scenery = new FrameLayout(getContext());
    // Cache the artwork separately from the two moving light layers.
    scenery.setLayerType(LAYER_TYPE_HARDWARE, null);
    addView(scenery, new LayoutParams(-1, -1));
    // Transform the whole background layer. The rail and captions keep their screen coordinates.
    ObjectAnimator pan =
        ObjectAnimator.ofPropertyValuesHolder(
            scenery,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1.09f, 1.17f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.09f, 1.17f),
            PropertyValuesHolder.ofFloat(View.TRANSLATION_X, -ui.px(73), ui.px(95)),
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, ui.px(27), -ui.px(44)));
    pan.setDuration(16000);
    pan.setRepeatMode(ValueAnimator.REVERSE);
    pan.setRepeatCount(ValueAnimator.INFINITE);
    art = artLayer();
    previousArt = artLayer();
    View shade = new View(getContext());
    shade.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {0xb0000612, 0x50071021, 0xff040914}));
    addView(shade, new LayoutParams(-1, -1));
    drift.playTogether(pan, ribbon(false), ribbon(true));
    place(ui.text("Fudge TV", 38, Color.WHITE), 102, 29, -2, -2);
    TextClock clock = new TextClock(getContext());
    clock.setTypeface(ui.font);
    clock.setTextColor(Color.WHITE);
    clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(32));
    place(clock, 1670, 32, -2, -2);
    rail = new FrameLayout(getContext());
    rail.setClipChildren(false);
    place(rail, 102, 154, 1730, 220);
    label = ui.text("", 39, Color.WHITE);
    label.setSingleLine(true);
    place(label, 321, 287, 600, 62);
    cards = new RecyclerView(getContext());
    layout = new LinearLayoutManager(getContext(), RecyclerView.HORIZONTAL, false);
    cards.setLayoutManager(layout);
    cards.setClipToPadding(false);
    cards.setClipChildren(false);
    cards.setPadding(ui.px(102), 0, ui.px(80), 0);
    cards.setItemAnimator(null);
    cards.setOverScrollMode(OVER_SCROLL_NEVER);
    cards.setFocusable(false);
    adapter = new NativeCardAdapter(ui, images, NativeCard.Kind.WATCH, cards, activate, true);
    adapter.setAnimateRemovals(false);
    adapter.setOnFocusedCard(
        id -> {
          if (WATCH.equals(displayed)) lastWatch = id;
          for (NativeCard item : adapter.getCurrentList())
            if (item.id.equals(id)) {
              preview(item);
              break;
            }
        });
    cards.setAdapter(adapter);
    place(cards, 0, 463, 1920, 496);
    empty = ui.text("", 32, Color.WHITE);
    place(empty, 102, 625, 1630, -2);
  }

  // Draw the fine strands once. Only texture transforms change during idle animation.
  private ObjectAnimator ribbon(boolean near) {
    View silk =
        new View(getContext()) {
          private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
          private final Path line = new Path();
          private final android.graphics.LinearGradient light =
              new android.graphics.LinearGradient(
                  0,
                  0,
                  2400,
                  0,
                  near
                      ? new int[] {0x006deafa, 0x702a92ff, 0xca98ffff, 0x805876ff, 0x006c61ff}
                      : new int[] {0x00ac77ff, 0x806361ed, 0x987692ff, 0xc6f49dff, 0x00a560ff},
                  null,
                  android.graphics.Shader.TileMode.CLAMP);

          @Override
          protected void onDraw(Canvas c) {
            c.scale(ui.scale, ui.scale);
            paint.setStyle(Paint.Style.STROKE);
            paint.setShader(light);
            for (int i = 0; i <= 160; i++) {
              float t = i / 160f;
              line.reset();
              if (near) {
                line.moveTo(0, 420 + 130 * t);
                line.cubicTo(770, 560 - 530 * t, 1350, 440 + 220 * t, 2400, 45 + 380 * t);
              } else {
                line.moveTo(0, 100 + 340 * t);
                line.cubicTo(920, 690 - 280 * t, 1400, 50 + 480 * t, 2400, 370 - 280 * t);
              }
              float intensity = (1 - t) * (1 - t);
              paint.setStrokeWidth(5);
              paint.setAlpha((int) (20 * intensity));
              c.drawPath(line, paint);
              if (i % 5 == 0) {
                paint.setStrokeWidth(i == 0 ? 1.8f : 1);
                paint.setAlpha((int) ((i == 0 ? 165 : 62) * intensity));
                c.drawPath(line, paint);
              }
            }
          }
        };
    silk.setLayerType(LAYER_TYPE_HARDWARE, null);
    place(silk, -240, 80, 2400, 680);
    int distance = ui.px(190) * (near ? 1 : -1);
    ObjectAnimator wave =
        ObjectAnimator.ofPropertyValuesHolder(
            silk,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_X, -distance, distance),
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, distance * .20f, -distance * .22f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, near ? .78f : 1.16f, near ? 1.2f : .72f),
            PropertyValuesHolder.ofFloat(View.ROTATION, near ? -3 : 5, near ? 4 : -4));
    wave.setDuration(near ? 8900 : 13700);
    wave.setRepeatMode(ValueAnimator.REVERSE);
    wave.setRepeatCount(ValueAnimator.INFINITE);
    return wave;
  }

  private ImageView artLayer() {
    ImageView layer = new ImageView(getContext());
    layer.setScaleType(ImageView.ScaleType.CENTER_CROP);
    scenery.addView(layer, new LayoutParams(-1, -1));
    return layer;
  }

  @Override
  public void onVisibilityAggregated(boolean visible) {
    super.onVisibilityAggregated(visible);
    updateDrift(visible && hasWindowFocus());
  }

  @Override
  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    updateDrift(focused && isShown());
  }

  private void updateDrift(boolean visible) {
    if (released || !active || NativeUi.reducedMotion()) {
      drift.cancel();
      scenery.setScaleX(1);
      scenery.setScaleY(1);
      scenery.setTranslationX(0);
      scenery.setTranslationY(0);
    } else if (!visible) {
      if (drift.isRunning()) drift.pause();
    } else if (drift.isPaused()) drift.resume();
    else if (!drift.isStarted()) drift.start();
  }

  private void place(View v, int x, int y, int w, int h) {
    LayoutParams lp = new LayoutParams(w < 0 ? w : ui.px(w), h < 0 ? h : ui.px(h));
    lp.leftMargin = Math.round(x * ui.scale);
    lp.topMargin = ui.px(y);
    addView(v, lp);
  }

  private void preview(NativeCard card) {
    String uri = card == null ? "" : card.art;
    if (uri == null) uri = "";
    if (uri.equals(backdrop)) return;
    backdrop = uri;
    removeCallbacks(loadArt);
    if (uri.isEmpty()) loadArtwork();
    else postDelayed(loadArt, 140);
  }

  private final Runnable loadArt = this::loadArtwork;

  private void loadArtwork() {
    if (art.getDrawable() != null && active && isShown() && !NativeUi.reducedMotion()) {
      previousArt.animate().cancel();
      previousArt.setImageDrawable(art.getDrawable());
      previousArt.setAlpha(art.getAlpha());
      previousArt
          .animate()
          .alpha(0)
          .setDuration(440)
          .withEndAction(() -> previousArt.setImageDrawable(null))
          .start();
    } else if (NativeUi.reducedMotion()) {
      previousArt.animate().cancel();
      previousArt.setImageDrawable(null);
    }
    images.clear(art);
    art.setImageDrawable(null);
    // Bilinear upscaling softens this low-resolution preview without a per-frame blur pass.
    if (!backdrop.isEmpty()) images.load(art, backdrop, 42, 24);
  }

  void render(
      List<NativeCard> apps,
      List<NativeCard> watch,
      String appId,
      List<NativeCard> shared,
      List<NativeCard> discover,
      List<NativeCard> inputs,
      String watchMessage,
      String appMessage,
      String discoverMessage) {
    // Keep the remaining apps in their existing recency order without mutating Classic.
    List<NativeCard> ordered = new ArrayList<>();
    for (NativeCard app : apps) {
      if (!app.enabled) continue;
      if ("com.stremio.one".equals(app.app.id)) ordered.add(0, app);
      else ordered.add(app);
    }
    List<String> next = new ArrayList<>();
    next.add(WATCH);
    next.add(DISCOVER);
    for (NativeCard card : ordered) next.add(card.app.id);
    next.add(INPUTS);
    if (!next.equals(keys)) {
      boolean focused = rail.hasFocus();
      if (!next.contains(selected)) selected = WATCH;
      rail.removeAllViews();
      keys.clear();
      tiles.clear();
      frames.clear();
      addTile(WATCH, "Continue Watching", null, R.drawable.continue_icon);
      addTile(DISCOVER, "Discover", null, R.drawable.discover_icon);
      for (NativeCard app : ordered) addTile(app.app.id, app.title, app, 0);
      addTile(INPUTS, "Inputs & controls", null, R.drawable.inputs_icon);
      positionTiles(true);
      if (focused) focusRail();
    }
    List<NativeCard> content;
    String message;
    switch (selected) {
      case WATCH:
        content = watch;
        message = watchMessage;
        break;
      case DISCOVER:
        content = discover;
        message = discoverMessage;
        break;
      case INPUTS:
        content = inputs;
        message = "";
        break;
      default:
        if (!selected.equals(appId)) return;
        content = shared.isEmpty() ? discover : shared;
        message = appMessage;
    }
    boolean changed = !selected.equals(displayed);
    if (!changed && programs.equals(content)) {
      if (content.isEmpty()) empty.setText(message);
      return;
    }
    displayed = selected;
    programs = content;
    empty.setText(message);
    empty.setVisibility(content.isEmpty() ? VISIBLE : GONE);
    if (content.isEmpty() && (pending || cards.hasFocus())) focusRail();
    if (changed) {
      cards.stopScroll();
      adapter.submitList(null);
      layout.scrollToPositionWithOffset(0, 0);
    }
    adapter.submitList(
        content,
        () -> {
          if (released) return;
          if (!cards.hasFocus())
            preview(WATCH.equals(displayed) && !programs.isEmpty() ? programs.get(0) : null);
          if (pending) focusContent();
        });
  }

  private void addTile(String key, String title, NativeCard app, int icon) {
    int index = keys.size();
    keys.add(key);
    ImageView tile = new ImageView(getContext());
    tiles.add(tile);
    tile.setFocusableInTouchMode(true);
    tile.setDefaultFocusHighlightEnabled(false);
    tile.setContentDescription(title);
    tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
    tile.setPivotX(0);
    tile.setPivotY(0);
    GradientDrawable surface = ui.surface(0xff152544, 19);
    if (WATCH.equals(key) || DISCOVER.equals(key)) {
      surface.setOrientation(GradientDrawable.Orientation.TL_BR);
      surface.setColors(
          DISCOVER.equals(key)
              ? new int[] {0xff21bcae, 0xff0878a6, 0xff172578}
              : new int[] {0xff08c6ea, 0xff3259ed, 0xff7928ce});
    }
    tile.setBackground(surface);
    tile.setClipToOutline(true);
    if (app != null) images.showApp(tile, app.app, true);
    else tile.setImageResource(icon);
    tile.setOnClickListener(
        v -> {
          if (app == null) enter();
          else activate.accept(app);
        });
    View frame = ui.consoleFrame(19, 6, 2);
    int edge = ui.px(6);
    frame.setPivotX(edge);
    frame.setPivotY(edge);
    LayoutParams bounds = new LayoutParams(ui.px(123) + 2 * edge, ui.px(123) + 2 * edge);
    bounds.leftMargin = index * ui.px(147) - edge;
    bounds.topMargin = -edge;
    rail.addView(frame, bounds);
    frames.add(frame);
    tile.setOnFocusChangeListener(
        (v, focus) -> {
          frame.setVisibility(focus ? VISIBLE : INVISIBLE);
          if (!focus) return;
          pending = false;
          selected = key;
          positionTiles(false);
          removeCallbacks(changeSource);
          if (!key.equals(displayed)) postDelayed(changeSource, 170);
          else preview(WATCH.equals(key) && !programs.isEmpty() ? programs.get(0) : null);
        });
    LayoutParams lp = new LayoutParams(ui.px(123), ui.px(123));
    lp.leftMargin = index * ui.px(147);
    rail.addView(tile, lp);
  }

  private void positionTiles(boolean instant) {
    int pos = keys.indexOf(selected);
    for (int i = 0; i < tiles.size(); i++) {
      int shift = i > pos ? ui.px(69) : 0;
      float scale = i == pos ? 192f / 123 : 1;
      NativeUi.move(tiles.get(i), shift, scale, instant);
      NativeUi.move(frames.get(i), shift, scale, instant);
    }
    label.setText(tiles.get(pos).getContentDescription());
    NativeUi.move(label, pos * ui.px(147), 1, instant);
  }

  void focusRail() {
    pending = false;
    tiles.get(keys.indexOf(selected)).requestFocus();
  }

  boolean backToRail() {
    if (!cards.hasFocus() && !pending) return false;
    focusRail();
    return true;
  }

  private void enter() {
    removeCallbacks(changeSource);
    if (!selected.equals(displayed)) changeSource.run();
    if (!programs.isEmpty()) {
      pending = true;
      pendingPosition = 0;
      if (WATCH.equals(displayed) && lastWatch != null)
        for (int i = 0; i < programs.size(); i++)
          if (lastWatch.equals(programs.get(i).id)) pendingPosition = i;
      focusContent();
    }
  }

  private void focusContent() {
    int position = Math.min(pendingPosition, programs.size() - 1);
    if (position < 0) {
      pending = false;
      return;
    }
    pendingPosition = position;
    RecyclerView.ViewHolder target = cards.findViewHolderForAdapterPosition(position);
    if (target != null && !cards.hasPendingAdapterUpdates()) {
      pending = false;
      target.itemView.requestFocus();
      return;
    }
    layout.scrollToPositionWithOffset(position, 0);
    final int targetPosition = position;
    cards.addOnLayoutChangeListener(
        new OnLayoutChangeListener() {
          @Override
          public void onLayoutChange(
              View view,
              int left,
              int top,
              int right,
              int bottom,
              int oldLeft,
              int oldTop,
              int oldRight,
              int oldBottom) {
            cards.removeOnLayoutChangeListener(this);
            if (!pending
                || pendingPosition != targetPosition
                || !rail.hasFocus()
                || !isShown()
                || released) return;
            pending = false;
            RecyclerView.ViewHolder ready = cards.findViewHolderForAdapterPosition(targetPosition);
            if (ready != null) ready.itemView.requestFocus();
          }
        });
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (e.getAction() == KeyEvent.ACTION_DOWN) {
      int k = e.getKeyCode();
      if (k == KeyEvent.KEYCODE_DPAD_UP) {
        if (!backToRail()) header.run();
        return true;
      }
      if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
        if (rail.hasFocus() && !pending) enter();
        return true;
      }
      if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
        int step = k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
        if (cards.hasFocus()) return adapter.moveHorizontal(step);
        // A held direction may arrive before RecyclerView attaches the requested card.
        if (pending) {
          pendingPosition = Math.max(0, Math.min(programs.size() - 1, pendingPosition + step));
          focusContent();
          return true;
        }
        int i = keys.indexOf(selected) + step;
        if (i >= 0 && i < tiles.size()) tiles.get(i).requestFocus();
        return true;
      }
    }
    return super.dispatchKeyEvent(e);
  }

  void setActive(boolean active) {
    this.active = active;
    updateDrift(isShown() && hasWindowFocus());
    adapter.setInstant(!active);
    if (!active) pending = false;
  }

  void release() {
    released = true;
    drift.cancel();
    previousArt.animate().cancel();
    previousArt.setImageDrawable(null);
    pending = false;
    removeCallbacks(changeSource);
    removeCallbacks(loadArt);
    images.clear(art);
    cards.setAdapter(null);
  }
}
