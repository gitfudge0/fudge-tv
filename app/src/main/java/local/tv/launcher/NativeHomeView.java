package local.tv.launcher;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Framework-native TV presentation: no browser, bridge, or web runtime. */
// Constructed programmatically with its image loader and event owner; never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
final class NativeHomeView extends FrameLayout {
  interface Listener {
    void onSearch(String query);

    void onCancelSearch();

    void onDetails(JSONObject item);

    void onCancelDetails();

    void onOpenTitle(JSONObject item);

    void onResumeProgram(String id);

    void onLaunchApp(String id);

    void onControls();

    void onAllApps();

    void onRefresh();

    void onInput(String id);

    void onSystemHome();

    void onSystemSettings();
  }

  private final NativeUi ui;
  private ConsoleHome console;
  private final android.content.SharedPreferences appearance;
  private final NativeImages images;
  private final Listener listener;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final RecyclerView homeRows, searchRows;
  private final NativeRowAdapter homeAdapter, searchAdapter;
  private final LinearLayout nav, searchPage;
  private final TextView searchStatus;
  private final Button homeButton, searchButton, settingsButton;
  private final EditText searchInput;
  private Library.Snapshot snapshot = new Library.Snapshot();
  private List<JSONObject> catalog = Collections.emptyList(), searchItems = Collections.emptyList();
  private String selectedAppId;
  private String catalogMessage = "The catalog is loading. Your streaming apps remain available.";
  private boolean appSearchPending;
  private List<Library.Program> appSearchItems = Collections.emptyList();
  private String searchMessage = "", query = "", submittedQuery = "";
  private boolean active, searchVisible, searchPending, released, catalogStale;
  private Dialog dialog, exitingDialog;
  private View exitingPanel;
  private int dialogGeneration;
  private android.animation.ValueAnimator scrimAnimator;
  private ScrollView dialogScroll;
  private android.view.ViewGroup dialogPanel;
  private boolean dialogSwap, initialRevealDone;
  private int pageMotionGeneration;
  private Button refreshButton;
  private boolean refreshBusy;
  private String dialogKind = "";
  private View dialogReturnFocus;
  private JSONObject detailItem;
  private boolean startupFocusPending = true;
  private final Runnable submitSearch = this::submitPendingSearch;

  private void submitPendingSearch() {
    if (active && searchVisible && searchPending && !query.isEmpty()) {
      submittedQuery = query;
      listener.onSearch(query);
    }
  }

  NativeHomeView(Context context, NativeImages images, Listener listener) {
    this(
        context,
        images,
        listener,
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE));
  }

  NativeHomeView(
      Context context,
      NativeImages images,
      Listener listener,
      android.content.SharedPreferences appearance) {
    super(context);
    setId(R.id.native_home);
    this.ui = new NativeUi(context);
    this.appearance = appearance;
    this.images = images;
    this.listener = listener;
    setBackgroundColor(NativeUi.BACKGROUND);
    setClipChildren(true);
    setClipToPadding(false);
    View background = new View(context);
    background.setId(R.id.home_wallpaper);
    background.setBackgroundResource(R.drawable.home_background);
    addView(background, new FrameLayout.LayoutParams(-1, -1));

    homeRows = verticalList();
    homeRows.setId(R.id.home_rows);
    homeAdapter = new NativeRowAdapter(ui, images, null, this::activateCard);
    homeAdapter.setOnFocusedCard(
        (row, card) -> {
          if ("apps".equals(row) && card.app != null && !card.app.id.equals(selectedAppId)) {
            selectedAppId = card.app.id;
            renderHome();
          }
        });
    homeAdapter.setInitialTopInset(
        Math.round(context.getResources().getDisplayMetrics().heightPixels * .15f));
    homeRows.setAdapter(homeAdapter);
    // Clip scrolling content below the fixed glass header, with the existing initial top inset.
    homeRows.setClipChildren(true);
    homeRows.setClipToPadding(true);
    FrameLayout.LayoutParams homeLayout = new FrameLayout.LayoutParams(-1, -1);
    homeLayout.topMargin =
        Math.round(context.getResources().getDisplayMetrics().heightPixels * .15f);
    addView(homeRows, homeLayout);

    searchPage = new LinearLayout(context);
    searchPage.setOrientation(LinearLayout.VERTICAL);
    searchPage.setPadding(0, ui.px(165), 0, 0);
    searchPage.setVisibility(GONE);
    TextView searchHeading = ui.text("Search", 48, Color.WHITE);
    searchHeading.setPadding(ui.px(80), 0, 0, ui.px(18));
    searchPage.addView(searchHeading);
    searchInput = new EditText(context);
    searchInput.setId(R.id.search_input);
    searchInput.setSingleLine(true);
    searchInput.setTypeface(ui.font);
    searchInput.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(30));
    searchInput.setTextColor(Color.WHITE);
    searchInput.setHintTextColor(NativeUi.MUTED);
    searchInput.setHint("Apps, movies, series…");
    searchInput.setContentDescription("Search apps and titles");
    searchInput.setBackground(ui.surface(0x18ffffff, 12));
    searchInput.setOnFocusChangeListener((v, focused) -> ui.inputFocus(searchInput, focused));
    searchInput.setPadding(ui.px(20), ui.px(17), ui.px(20), ui.px(17));
    LinearLayout.LayoutParams inputLayout = new LinearLayout.LayoutParams(ui.px(1100), ui.px(78));
    inputLayout.leftMargin = ui.px(80);
    searchPage.addView(searchInput, inputLayout);
    searchStatus = ui.text("Enter a name to search your apps and Cinemeta.", 22, NativeUi.MUTED);
    searchStatus.setId(R.id.search_status);
    searchStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    searchStatus.setPadding(ui.px(80), ui.px(20), 0, ui.px(20));
    searchPage.addView(searchStatus);
    searchRows = verticalList();
    searchRows.setId(R.id.search_rows);
    searchAdapter = new NativeRowAdapter(ui, images, null, this::activateCard);
    searchRows.setAdapter(searchAdapter);
    searchPage.addView(searchRows, new LinearLayout.LayoutParams(-1, 0, 1));
    addView(searchPage, new FrameLayout.LayoutParams(-1, -1));
    searchInput.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence s, int start, int before, int count) {
            queryChanged(s.toString());
          }

          @Override
          public void afterTextChanged(Editable e) {}
        });
    searchInput.setOnKeyListener(
        (v, keyCode, event) -> {
          if (keyCode == KeyEvent.KEYCODE_DPAD_UP && event.getAction() == KeyEvent.ACTION_DOWN) {
            hideKeyboard();
            focusSearchNavigation();
            return true;
          }
          if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
            hideKeyboard();
            return false;
          }
          return false;
        });

    nav = new LinearLayout(context);
    nav.setId(R.id.home_header);
    nav.setOrientation(LinearLayout.HORIZONTAL);
    nav.setGravity(Gravity.CENTER_VERTICAL);
    nav.setPadding(ui.px(5), ui.px(5), ui.px(5), ui.px(5));
    GradientDrawable capsule = ui.surface(0x88151619, 30);
    capsule.setStroke(ui.px(1), 0x1cffffff);
    nav.setBackground(capsule);
    homeButton = ui.navButton(0, "Home", this::showHome);
    searchButton = ui.navButton(1, "Search", this::showSearch);
    settingsButton = ui.navButton(2, "Settings", this::showSettings);
    for (Button button : new Button[] {homeButton, searchButton, settingsButton}) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.px(44), ui.px(44));
      if (nav.getChildCount() > 0) lp.leftMargin = ui.px(6);
      nav.addView(button, lp);
      button.setPadding(0, 0, 0, 0);
      button.setOnKeyListener(
          (v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                && event.getAction() == KeyEvent.ACTION_DOWN) {
              if (searchVisible) searchInput.requestFocus();
              else focusHomeContent();
              return true;
            }
            return false;
          });
    }
    homeButton.setId(R.id.nav_home);
    searchButton.setId(R.id.nav_search);
    settingsButton.setId(R.id.nav_settings);
    FrameLayout.LayoutParams navLayout = new FrameLayout.LayoutParams(-2, -2);
    navLayout.leftMargin = ui.px(80);
    navLayout.topMargin = ui.px(26);
    addView(nav, navLayout);
    nav.setElevation(ui.px(15));
    configureTheme(appearance.getBoolean("console", true));
    renderHome();
    updateNavigationSelection();
    getViewTreeObserver()
        .addOnGlobalLayoutListener(
            new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
              @Override
              public void onGlobalLayout() {
                tryStartupFocus();
                if (!startupFocusPending) getViewTreeObserver().removeOnGlobalLayoutListener(this);
              }
            });
  }

  private boolean startupLayoutRequested, startupLayoutReady;

  private void focusHomeContent() {
    if (console != null) console.focusRail();
    else homeAdapter.focusFirst(() -> homeButton.requestFocus());
  }

  private void configureTheme(boolean useConsole) {
    if (useConsole && console == null) {
      homeAdapter.cancelPendingFocus();
      homeRows.setVisibility(GONE);
      console =
          new ConsoleHome(
              ui,
              images,
              this::activateCard,
              id -> {
                selectedAppId = id;
                renderHome();
              },
              () -> homeButton.requestFocus());
      console.setActive(active);
      addView(console, indexOfChild(homeRows) + 1, new FrameLayout.LayoutParams(-1, -1));
    } else if (!useConsole && console != null) {
      console.release();
      removeView(console);
      console = null;
      homeRows.setVisibility(VISIBLE);
    }
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) nav.getLayoutParams();
    lp.gravity = Gravity.TOP | (useConsole ? Gravity.END : Gravity.START);
    lp.rightMargin = useConsole ? ui.px(272) : 0;
    nav.setLayoutParams(lp);
  }

  private void tryStartupFocus() {
    if (!startupFocusPending || released || !active || !hasWindowFocus()) return;
    if (console != null) {
      startupFocusPending = false;
      focusHomeContent();
      return;
    }
    if (snapshot.apps.isEmpty() && snapshot.watchNextLoading || homeAdapter.hasPendingRows())
      return;
    if (!startupLayoutRequested) {
      startupLayoutRequested = true;
      // Real rows may have been inserted above the initial Inputs-only adapter anchor.
      // Restore the initial inset before applying focus against the resulting geometry.
      homeRows.post(
          () -> {
            if (!startupFocusPending || released) return;
            homeRows
                .getViewTreeObserver()
                .addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                      @Override
                      public void onGlobalLayout() {
                        homeRows.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        startupLayoutReady = true;
                        tryStartupFocus();
                      }
                    });
            ((LinearLayoutManager) homeRows.getLayoutManager()).scrollToPositionWithOffset(0, 0);
            homeRows.requestLayout();
          });
      return;
    }
    if (!startupLayoutReady) return;
    focusHomeContent();
    startupFocusPending = false;
    if (!initialRevealDone) {
      initialRevealDone = true;
      NativeUi.reveal(homeRows, ui.px(14));
    }
  }

  @Override
  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused) {
      tryStartupFocus();
      homeAdapter.onWindowFocusAvailable();
      searchAdapter.onWindowFocusAvailable();
    }
  }

  private void updateNavigationSelection() {
    boolean settings =
        "settings".equals(dialogKind) || "apps".equals(dialogKind) || "theme".equals(dialogKind);
    homeButton.setSelected(!searchVisible && !settings);
    searchButton.setSelected(searchVisible && !settings);
    settingsButton.setSelected(settings);
    for (Button button : new Button[] {homeButton, searchButton, settingsButton}) {
      ui.updateNavMotion(button);
      button.setStateDescription(
          button.isSelected() ? getContext().getString(R.string.current_page) : null);
    }
  }

  private void focusSearchNavigation() {
    searchButton.requestFocus();
  }

  private RecyclerView verticalList() {
    RecyclerView list = new RecyclerView(getContext());
    list.setLayoutManager(new LinearLayoutManager(getContext()));
    list.setItemAnimator(null);
    list.setPreserveFocusAfterLayout(true);
    list.setClipChildren(false);
    list.setClipToPadding(false);
    list.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
    list.setOverScrollMode(OVER_SCROLL_NEVER);
    return list;
  }

  private static boolean isDescendant(View ancestor, View view) {
    for (android.view.ViewParent p = view.getParent(); p != null; p = p.getParent())
      if (p == ancestor) return true;
    return false;
  }

  void renderSnapshot(Library.Snapshot snapshot) {
    this.snapshot = snapshot;
    renderHome();
    if (searchVisible) renderSearchRows();
  }

  void renderCatalog(JSONObject result) {
    catalog = items(result.optJSONArray("items"));
    catalogStale = result.optBoolean("stale");
    catalogMessage =
        result.optString(
            "message", "The catalog is unavailable. Your streaming apps remain available.");
    renderHome();
  }

  void renderAppSearch(List<Library.Program> results, boolean finished) {
    appSearchPending = !finished;
    appSearchItems = new ArrayList<>(results);
    renderSearchRows();
  }

  void renderSearch(JSONObject result) {
    searchPending = false;
    searchItems = items(result.optJSONArray("items"));
    searchMessage = result.optString("message");
    renderSearchRows();
  }

  private static List<JSONObject> items(JSONArray array) {
    LinkedHashMap<String, JSONObject> unique = new LinkedHashMap<>();
    if (array != null)
      for (int i = 0; i < array.length(); i++) {
        JSONObject item = array.optJSONObject(i);
        if (item != null && !item.optString("key").isEmpty())
          unique.put(item.optString("key"), item);
      }
    return new ArrayList<>(unique.values());
  }

  private void renderHome() {
    List<NativeRowAdapter.Row> rows = new ArrayList<>();
    List<NativeCard> watch = new ArrayList<>();
    for (Library.Program program : snapshot.programs) watch.add(NativeCard.program(program, true));
    if (!watch.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "watch",
              "Continue Watching",
              watch.isEmpty()
                  ? snapshot.programStatus
                  : snapshot.watchNextLoading ? "Updating shared history…" : "",
              NativeCard.Kind.WATCH,
              watch));
    List<NativeCard> apps = new ArrayList<>();
    for (Library.App app : snapshot.apps) apps.add(NativeCard.app(app));
    rows.add(
        new NativeRowAdapter.Row(
            "apps", "Your apps", "Most recently opened", NativeCard.Kind.APP, apps));
    Library.App selected = null;
    for (Library.App app : snapshot.apps)
      if (app.launch != null && app.id.equals(selectedAppId)) selected = app;
    if (selected == null)
      for (Library.App app : snapshot.apps)
        if (app.launch != null) {
          selected = app;
          break;
        }
    selectedAppId = selected == null ? null : selected.id;
    homeAdapter.setSelectedApp(selectedAppId == null ? null : "app:" + selectedAppId);
    List<NativeCard> recommendations = new ArrayList<>();
    Set<String> seenPrograms = new HashSet<>();
    if (selected != null)
      for (Library.Channel channel : snapshot.channels)
        if (selected.id.equals(channel.owner))
          for (Library.Program program : channel.programs)
            if (selected.id.equals(program.owner) && seenPrograms.add(program.id))
              recommendations.add(NativeCard.recommendation(program));
    String recommendationSource =
        selected == null
            ? snapshot.apps.isEmpty() && snapshot.recommendationsLoading
                ? "Loading installed apps…"
                : "Highlight an installed app to see its shared recommendations."
            : recommendations.isEmpty()
                ? snapshot.recommendationsLoading
                    ? "Loading recommendations from " + selected.label + "…"
                    : ("error".equals(snapshot.channelCapability)
                            || "restricted".equals(snapshot.channelCapability)
                            || "unavailable".equals(snapshot.channelCapability)
                            || "disabled".equals(snapshot.channelCapability))
                        ? snapshot.channelStatus
                        : "No recommendations shared by " + selected.label + "."
                : selected.label
                    + " · Shared by this app"
                    + (snapshot.recommendationsLoading ? " · Updating…" : "");
    if (!recommendations.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "recommendations",
              "Recommendations",
              recommendationSource,
              NativeCard.Kind.RECOMMENDATION,
              recommendations,
              "recommendations:" + (selectedAppId == null ? "none" : selectedAppId)));
    List<NativeCard> discovery = new ArrayList<>();
    for (JSONObject item : catalog) discovery.add(NativeCard.title(item));
    if (!discovery.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "discovery",
              "Discover",
              catalogStale
                  ? "Previously fetched Cinemeta catalog"
                  : discovery.isEmpty()
                      ? catalogMessage
                      : "Live discovery from Cinemeta. Explore popular movies and series.",
              NativeCard.Kind.POSTER,
              discovery));
    List<NativeCard> inputs = new ArrayList<>();
    for (TvInputs.Entry input : snapshot.inputs) inputs.add(NativeCard.input(input));
    if (inputs.isEmpty())
      inputs.add(NativeCard.control("input-menu", "Inputs", "Open system input menu"));
    rows.add(
        new NativeRowAdapter.Row("inputs", "Inputs & controls", "", NativeCard.Kind.INPUT, inputs));
    if (console != null) {
      console.render(
          apps,
          watch,
          selectedAppId,
          recommendations,
          discovery,
          inputs,
          snapshot.programStatus,
          recommendationSource,
          catalogMessage);
      console.post(this::tryStartupFocus);
      return;
    }
    homeAdapter.submitList(rows);
    homeRows.post(this::tryStartupFocus);
  }

  private void activateCard(NativeCard card) {
    if (!card.enabled) return;
    hideKeyboard();
    if (card.kind == NativeCard.Kind.INPUT) {
      if (card.id.equals("control:input-menu")) listener.onInput(null);
      else if (card.id.equals("control:system-settings")) listener.onSystemSettings();
      else if (card.id.equals("control:system-home")) listener.onSystemHome();
      else listener.onInput(card.id.substring("input:".length()));
    } else if (card.app != null && card.id.startsWith("appsearch:handoff:"))
      listener.onResumeProgram(card.id);
    else if (card.app != null) listener.onLaunchApp(card.app.id);
    else if (card.item != null) openDetails(card.item);
    else listener.onResumeProgram(card.id);
  }

  private void queryChanged(String value) {
    searchAdapter.cancelPendingFocus();
    main.removeCallbacks(submitSearch);
    listener.onCancelSearch();
    query = value.trim();
    submittedQuery = "";
    searchItems = Collections.emptyList();
    appSearchItems = Collections.emptyList();
    appSearchPending = !query.isEmpty();
    searchMessage = "";
    searchPending = !query.isEmpty();
    renderSearchRows();
    if (active && searchVisible && searchPending) main.postDelayed(submitSearch, 320);
  }

  private static boolean includeAppSearchProgram(Library.Program program) {
    return !program.searchHandoff && !"com.stremio.one".equals(program.owner);
  }

  private void renderSearchRows() {
    List<NativeRowAdapter.Row> rows = new ArrayList<>();
    List<NativeCard> apps = new ArrayList<>();
    if (!query.isEmpty())
      for (Library.App app : snapshot.allApps)
        if (app.launch != null
            && app.label.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))
          apps.add(NativeCard.app(app));
    if (!apps.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "search-apps", "Apps", "Installed TV apps", NativeCard.Kind.APP, apps));
    List<NativeCard> searchApps = new ArrayList<>();
    if (!query.isEmpty())
      for (Library.App app : snapshot.apps) {
        if (app.launch == null) continue;
        NativeCard searchApp = NativeCard.unavailableSearchApp(app);
        for (Library.Program handoff : appSearchItems)
          if (handoff.searchHandoff && app.id.equals(handoff.owner) && handoff.launch != null) {
            searchApp = NativeCard.searchApp(app, handoff);
            break;
          }
        searchApps.add(searchApp);
      }
    if (!searchApps.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "search-handoffs",
              "Search in your apps",
              "Open an app to search for “" + query + "”",
              NativeCard.Kind.APP,
              searchApps));
    List<NativeCard> shared = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    if (!query.isEmpty()) {
      List<Library.Program> candidates = new ArrayList<>(snapshot.programs);
      for (Library.Channel channel : snapshot.channels) candidates.addAll(channel.programs);
      for (Library.Program program : candidates)
        if (includeAppSearchProgram(program)
            && program.title.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))
            && seen.add(program.id)) shared.add(NativeCard.recommendation(program));
      for (Library.Program program : appSearchItems)
        if (includeAppSearchProgram(program) && seen.add(program.id))
          shared.add(NativeCard.recommendation(program));
    }
    if (!shared.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "search-shared",
              "From your apps",
              "Shared recommendations and app search results",
              NativeCard.Kind.RECOMMENDATION,
              shared));
    List<NativeCard> titles = new ArrayList<>();
    for (JSONObject item : searchItems) titles.add(NativeCard.title(item));
    if (!titles.isEmpty())
      rows.add(
          new NativeRowAdapter.Row(
              "search-titles", "Movies and series", "Cinemeta", NativeCard.Kind.POSTER, titles));
    String oldStatus = searchStatus.getText().toString();
    searchStatus.setText(
        query.isEmpty()
            ? "Enter a name to search your apps and Cinemeta."
            : searchPending || appSearchPending
                ? "Searching your apps and Cinemeta…"
                : !searchMessage.isEmpty() && shared.isEmpty()
                    ? searchMessage
                    : rows.isEmpty() ? "No apps or titles found." : "");
    searchAdapter.submitList(rows);
    if (active && searchVisible && !oldStatus.contentEquals(searchStatus.getText())) {
      NativeUi.reveal(searchStatus, ui.px(5));
      if (!searchPending && !appSearchPending && !rows.isEmpty())
        NativeUi.reveal(searchRows, ui.px(10));
    }
  }

  private void switchPage(boolean search) {
    int generation = ++pageMotionGeneration;
    View homePage = console == null ? homeRows : console;
    View incoming = search ? searchPage : homePage;
    View outgoing = search ? homePage : searchPage;
    incoming.animate().cancel();
    incoming.animate().withEndAction(null).setStartDelay(0);
    outgoing.animate().cancel();
    outgoing.animate().withEndAction(null).setStartDelay(0);
    ((android.view.ViewGroup) outgoing).setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
    outgoing.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    ((android.view.ViewGroup) incoming).setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
    incoming.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    boolean appearing = incoming.getVisibility() != VISIBLE;
    incoming.setVisibility(VISIBLE);
    if (NativeUi.reducedMotion() || !active) {
      incoming.setAlpha(1);
      incoming.setTranslationY(0);
      outgoing.setVisibility(GONE);
      outgoing.setAlpha(1);
      outgoing.setTranslationY(0);
      return;
    }
    outgoing
        .animate()
        .alpha(0)
        .translationY(-ui.px(10))
        .setDuration(180)
        .withEndAction(
            () -> {
              if (generation != pageMotionGeneration) return;
              outgoing.setVisibility(GONE);
              outgoing.setAlpha(1);
              outgoing.setTranslationY(0);
            })
        .start();
    if (appearing) {
      incoming.setAlpha(0);
      incoming.setTranslationY(ui.px(14));
    }
    incoming.animate().alpha(1).translationY(0).setDuration(200).start();
  }

  void showHome() {
    boolean changedPage = searchVisible;
    cancelRowFocus();
    startupFocusPending = false;
    closeDialog(false);
    hideKeyboard();
    main.removeCallbacks(submitSearch);
    listener.onCancelSearch();
    submittedQuery = "";
    searchVisible = false;
    updateNavigationSelection();
    if (changedPage) switchPage(false);
    homeRows.scrollToPosition(0);
    focusHomeContent();
  }

  void showSearch() {
    boolean changedPage = !searchVisible;
    cancelRowFocus();
    startupFocusPending = false;
    closeDialog(false);
    searchVisible = true;
    updateNavigationSelection();
    if (changedPage) switchPage(true);
    searchInput.requestFocus();
    ((InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
        .showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
    if (searchPending && active) main.postDelayed(submitSearch, 320);
  }

  boolean isSearchVisible() {
    return searchVisible;
  }

  void setActive(boolean active) {
    this.active = active;
    images.setActive(active);
    updateNavigationSelection();
    if (active) {
      tryStartupFocus();
    } else {
      if (scrimAnimator != null) scrimAnimator.cancel();
      if (exitingDialog != null) {
        if (exitingPanel != null) exitingPanel.animate().cancel();
        exitingDialog.dismiss();
        exitingDialog = null;
        exitingPanel = null;
      }
      if (dialogPanel != null) {
        dialogPanel.animate().cancel();
        dialogPanel.setAlpha(1);
        dialogPanel.setScaleX(1);
        dialogPanel.setScaleY(1);
        dialogPanel.setTranslationX(0);
        dialogPanel.setTranslationY(0);
        dialog.getWindow().setDimAmount(.7f);
      }
      switchPage(searchVisible);
      searchRows.animate().cancel();
      searchRows.setAlpha(1);
      searchRows.setTranslationY(0);
      searchStatus.animate().cancel();
      searchStatus.setAlpha(1);
      searchStatus.setTranslationY(0);
    }
    if (console != null) console.setActive(active);
    homeAdapter.setActive(active && console == null);
    searchAdapter.setActive(active);
    main.removeCallbacks(submitSearch);
    if (active && searchVisible && searchPending && submittedQuery.isEmpty())
      main.postDelayed(submitSearch, 320);
  }

  void release() {
    released = true;
    setActive(false);
    main.removeCallbacksAndMessages(null);
    closeDialog(false);
    if (console != null) console.release();
    homeRows.setAdapter(null);
    searchRows.setAdapter(null);
  }

  private void hideKeyboard() {
    ((InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
        .hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
  }

  private TextView detailType, detailTitle, detailMeta, detailDescription, detailCast;
  private ImageView detailArt;

  private void openDetails(JSONObject item) {
    if (item == null) return;
    showDetails(item);
    listener.onDetails(item);
  }

  void showDetails(JSONObject item) {
    boolean enrichment = "details".equals(dialogKind) && dialog != null;
    detailItem = item;
    if (!"details".equals(dialogKind) || dialog == null) {
      dialogContent("details");
      FrameLayout panel = new FrameLayout(getContext());
      panel.setBackground(ui.surface(0xff101216, 24));
      panel.setClipToOutline(true);
      detailArt = new ImageView(getContext());
      detailArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
      panel.addView(detailArt, new FrameLayout.LayoutParams(-1, -1));
      View lateral = new View(getContext());
      lateral.setBackground(
          new GradientDrawable(
              GradientDrawable.Orientation.LEFT_RIGHT,
              new int[] {0x65101216, 0x24101216, 0x00101216}));
      panel.addView(lateral, new FrameLayout.LayoutParams(-1, -1));
      View fade = new View(getContext());
      fade.setBackground(
          new GradientDrawable(
              GradientDrawable.Orientation.BOTTOM_TOP,
              new int[] {0xff101216, 0xf7101216, 0xcf101216, 0x65101216, 0x08101216, 0x00101216}));
      panel.addView(fade, new FrameLayout.LayoutParams(-1, -1));

      // The preview is a fixed surface. Budget text within its window rather
      // than allowing artwork intrinsic size or long copy to expand a ScrollView.
      LinearLayout copy =
          new LinearLayout(getContext()) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
              int budget = Math.max(ui.px(300), previewHeight() - ui.px(170));
              int unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
              float fontScale = getResources().getConfiguration().fontScale;
              detailTitle.setMaxLines(2);
              detailDescription.setMaxLines(4);
              detailMeta.setMaxLines(2);
              detailCast.setMaxLines(2);
              int titleSize = 88;
              detailTitle.setTextSize(
                  android.util.TypedValue.COMPLEX_UNIT_PX, titleSize * ui.scale * fontScale);
              super.onMeasure(widthSpec, unbounded);
              while (getMeasuredHeight() > budget && titleSize > 54) {
                titleSize -= 2;
                detailTitle.setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX, titleSize * ui.scale * fontScale);
                super.onMeasure(widthSpec, unbounded);
              }
              while (getMeasuredHeight() > budget && detailDescription.getMaxLines() > 2) {
                detailDescription.setMaxLines(detailDescription.getMaxLines() - 1);
                super.onMeasure(widthSpec, unbounded);
              }
              if (getMeasuredHeight() > budget) {
                detailCast.setMaxLines(1);
                detailMeta.setMaxLines(1);
                detailTitle.setMaxLines(1);
                super.onMeasure(widthSpec, unbounded);
              }
            }
          };
      copy.setOrientation(LinearLayout.VERTICAL);
      detailType = ui.text("", 20, 0xffe4d7bf);
      detailType.setLetterSpacing(.1f);
      copy.addView(detailType);
      detailTitle = ui.text("", 88, Color.WHITE);
      detailTitle.setTypeface(ui.font, android.graphics.Typeface.BOLD);
      detailTitle.setLetterSpacing(-.035f);
      detailTitle.setPadding(0, ui.px(16), 0, ui.px(20));
      copy.addView(detailTitle);
      detailMeta = ui.text("", 24, 0xffc6c8cd);
      copy.addView(detailMeta);
      detailDescription = ui.text("", 29, 0xffd0d1d6);
      detailDescription.setLineSpacing(0, 1.25f);
      detailDescription.setPadding(0, ui.px(28), 0, ui.px(20));
      copy.addView(detailDescription);
      detailCast = ui.text("", 21, NativeUi.MUTED);
      detailCast.setLineSpacing(0, 1.18f);
      copy.addView(detailCast);
      for (TextView text :
          new TextView[] {detailTitle, detailMeta, detailDescription, detailCast}) {
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
      }
      FrameLayout.LayoutParams copyLayout =
          new FrameLayout.LayoutParams(ui.px(960), -2, Gravity.BOTTOM | Gravity.START);
      copyLayout.leftMargin = ui.px(76);
      copyLayout.bottomMargin = ui.px(64);
      panel.addView(copy, copyLayout);

      LinearLayout handoff = new LinearLayout(getContext());
      handoff.setOrientation(LinearLayout.VERTICAL);
      Button open = ui.button("Open in Stremio", () -> listener.onOpenTitle(detailItem));
      open.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(25));
      handoff.addView(open, new LinearLayout.LayoutParams(-1, ui.px(82)));
      TextView note =
          ui.text(
              "Open this title in Stremio to see details and available streams.",
              19,
              NativeUi.MUTED);
      note.setPadding(0, ui.px(20), 0, 0);
      note.setLineSpacing(0, 1.2f);
      note.setMaxLines(3);
      note.setEllipsize(android.text.TextUtils.TruncateAt.END);
      handoff.addView(note);
      FrameLayout.LayoutParams actionLayout =
          new FrameLayout.LayoutParams(ui.px(420), -2, Gravity.BOTTOM | Gravity.END);
      actionLayout.rightMargin = ui.px(76);
      actionLayout.bottomMargin = ui.px(80);
      panel.addView(handoff, actionLayout);
      Button close = ui.button("✕", () -> closeDialog(true));
      close.setContentDescription("Close preview");
      close.setPadding(0, 0, 0, 0);
      FrameLayout.LayoutParams closeLayout =
          new FrameLayout.LayoutParams(ui.px(56), ui.px(56), Gravity.TOP | Gravity.END);
      closeLayout.topMargin = ui.px(28);
      closeLayout.rightMargin = ui.px(28);
      panel.addView(close, closeLayout);
      dialogScroll = null;
      dialog.setContentView(panel, new android.view.ViewGroup.LayoutParams(-1, -1));
      dialogPanel = panel;
      showDialog(open);
    }
    detailType.setText(
        getContext()
            .getString(
                R.string.media_type_source,
                getContext()
                    .getString(
                        "series".equals(item.optString("mediaType"))
                            ? R.string.media_series
                            : R.string.media_film)));
    detailTitle.setText(item.optString("title"));
    List<String> metadata = new ArrayList<>();
    String titleMetadata = NativeCard.metadata(item);
    if (!titleMetadata.isEmpty()) metadata.add(titleMetadata);
    String runtime = item.optString("runtime").trim();
    if (!runtime.isEmpty())
      metadata.add(
          runtime.matches("\\d+(?:\\.\\d+)?")
              ? getContext().getString(R.string.runtime_minutes, runtime)
              : runtime);
    String rating = item.optString("rating");
    if (!rating.isEmpty()) metadata.add(getContext().getString(R.string.imdb_rating, rating));
    detailMeta.setText(String.join(" · ", metadata));
    detailDescription.setText(
        item.optString("overview").isEmpty()
            ? "No description is currently available."
            : item.optString("overview"));
    List<String> cast = new ArrayList<>();
    JSONArray people = item.optJSONArray("cast");
    if (people != null)
      for (int i = 0; i < people.length() && cast.size() < 6; i++) {
        JSONObject person = people.optJSONObject(i);
        String name = person == null ? people.optString(i) : person.optString("name");
        if (!name.isEmpty()) cast.add(name);
      }
    detailCast.setVisibility(cast.isEmpty() ? GONE : VISIBLE);
    detailCast.setText(
        cast.isEmpty()
            ? ""
            : getContext().getString(R.string.starring_names, String.join(", ", cast)));
    images.load(
        detailArt, NativeCard.firstArt(item, "art", "poster"), ui.px(1650), previewHeight());
    dialog.setTitle(item.optString("title"));
    if (enrichment) {
      NativeUi.reveal(detailMeta, ui.px(4));
      NativeUi.reveal(detailDescription, ui.px(4));
      if (detailCast.getVisibility() == VISIBLE) NativeUi.reveal(detailCast, ui.px(4));
    }
  }

  void showSettings() {
    startupFocusPending = false;
    hideKeyboard();
    LinearLayout content = dialogContent("settings");
    content.addView(ui.text("MAKE YOURSELF AT HOME", 17, 0xffe4d7bf));
    TextView heading = ui.text("Your evening. Elevated.", 48, Color.WHITE);
    heading.setPadding(0, ui.px(20), 0, ui.px(20));
    content.addView(heading);
    TextView description =
        ui.text(
            "Continue Watching shows real history shared by your apps. Your apps are ordered by"
                + " most recently opened. Highlight an app to see its shared recommendations below."
                + " Discovery and search use live Cinemeta metadata; discovery titles open in"
                + " Stremio.",
            24,
            NativeUi.MUTED);
    description.setPadding(0, 0, 0, ui.px(25));
    content.addView(description);
    Button apps = ui.button("Your apps", this::showApps);
    content.addView(apps);
    addDialogAction(
        content, "Theme · " + (console == null ? "Classic" : "Console"), this::showThemes);
    addDialogAction(content, "TV controls & data access", listener::onControls);
    refreshButton =
        ui.button(
            refreshBusy ? "Refreshing…" : "Refresh",
            () -> {
              if (refreshBusy) return;
              setRefreshBusy(true);
              listener.onRefresh();
            });
    addDialogButton(content, refreshButton);
    TextView attribution =
        ui.text(
            "Movie and series metadata provided by Cinemeta.\n"
                + "Fudge Launcher 2.0 · Artwork and metadata belong to their respective owners.",
            18,
            NativeUi.MUTED);
    attribution.setPadding(0, ui.px(30), 0, 0);
    content.addView(attribution);
    showDialog(apps);
  }

  private void showThemes() {
    LinearLayout content = dialogContent("theme");
    content.addView(ui.text("Theme", 48, Color.WHITE));
    Button classic =
        ui.button(console == null ? "Classic · Current" : "Classic", () -> chooseTheme(false));
    Button modern =
        ui.button(console != null ? "Console · Current" : "Console", () -> chooseTheme(true));
    addDialogButton(content, classic);
    content.addView(
        ui.text("Separate rows for watch history, apps and recommendations.", 22, NativeUi.MUTED));
    addDialogButton(content, modern);
    content.addView(
        ui.text(
            "Continue Watching sits beside your apps. Move down to browse titles.",
            22,
            NativeUi.MUTED));
    showDialog(console == null ? classic : modern);
  }

  private void chooseTheme(boolean useConsole) {
    appearance.edit().putBoolean("console", useConsole).apply();
    configureTheme(useConsole);
    homeAdapter.setActive(active && !useConsole);
    renderHome();
    showHome();
  }

  void setRefreshBusy(boolean busy) {
    if (refreshBusy == busy) return;
    refreshBusy = busy;
    if (refreshButton != null) {
      refreshButton.setText(busy ? "Refreshing…" : "Refresh");
      refreshButton.setStateDescription(busy ? "Refreshing" : "Refresh complete");
      NativeUi.reveal(refreshButton, ui.px(3));
    }
  }

  private void showApps() {
    LinearLayout content = dialogContent("apps");
    content.addView(ui.text("Your apps", 48, Color.WHITE));
    content.addView(
        ui.text(
            snapshot.usageEnabled
                ? "Most recently opened, including launches outside this home."
                : "Most recently opened from this home.",
            24,
            NativeUi.MUTED));
    View first = null;
    for (Library.App app : snapshot.apps) {
      Button button =
          ui.button(
              app.label + (app.launch == null ? " · Not installed" : ""),
              () -> listener.onLaunchApp(app.id));
      button.setEnabled(app.launch != null);
      addDialogButton(content, button);
      if (first == null && button.isEnabled()) first = button;
    }
    Button all = ui.button("All installed TV apps", listener::onAllApps);
    addDialogButton(content, all);
    showDialog(first == null ? all : first);
  }

  private void addDialogAction(LinearLayout content, String title, Runnable action) {
    addDialogButton(content, ui.button(title, action));
  }

  private void addDialogButton(LinearLayout content, Button button) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
    lp.topMargin = ui.px(16);
    content.addView(button, lp);
  }

  private LinearLayout dialogContent(String kind) {
    ++dialogGeneration;
    refreshButton = null;
    if (exitingDialog != null) {
      if (exitingPanel != null) exitingPanel.animate().cancel();
      exitingDialog.dismiss();
      exitingDialog = null;
      exitingPanel = null;
    }
    if (scrimAnimator != null) scrimAnimator.cancel();
    cancelRowFocus();
    View restore = dialog == null ? findFocus() : dialogReturnFocus;
    boolean reuse = dialog != null && !"details".equals(dialogKind) && !"details".equals(kind);
    if (reuse && dialogPanel != null) {
      dialogPanel.animate().cancel();
      dialogPanel.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
    }
    if (!reuse) closeDialog(false);
    dialogSwap = reuse;
    dialogReturnFocus = restore;
    dialogKind = kind;
    updateNavigationSelection();
    if (!reuse) {
      dialog = new Dialog(getContext());
      dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
      dialogScroll = new ScrollView(getContext());
    }
    ScrollView scroll = dialogScroll;
    scroll.removeAllViews();
    scroll.setFillViewport(false);
    LinearLayout content = new LinearLayout(getContext());
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(ui.px(35), ui.px(30), ui.px(35), ui.px(35));
    content.setBackground(ui.surface(0xff17191d, 22));
    Button close = ui.button("✕", () -> closeDialog(true));
    close.setContentDescription("Close");
    close.setPadding(0, 0, 0, 0);
    LinearLayout.LayoutParams closeLayout = new LinearLayout.LayoutParams(ui.px(50), ui.px(50));
    closeLayout.gravity = Gravity.END;
    content.addView(close, closeLayout);
    scroll.addView(content);
    dialogPanel = content;
    if (!reuse) dialog.setContentView(scroll);
    dialog.setOnKeyListener(
        (d, code, event) -> {
          if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
            if ("apps".equals(dialogKind) || "theme".equals(dialogKind)) showSettings();
            else closeDialog(true);
            return true;
          }
          return false;
        });
    dialog.setOnCancelListener(d -> closeDialog(true));
    return content;
  }

  private int previewHeight() {
    return Math.min(ui.px(860), Math.round(getResources().getDisplayMetrics().heightPixels * .9f));
  }

  private void showDialog(View first) {
    dialog.show();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawableResource(android.R.color.transparent);
      window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      window.setWindowAnimations(0);
      window.setDimAmount(.7f);
      window.setLayout(
          "details".equals(dialogKind) ? ui.px(1650) : ui.px(850),
          "details".equals(dialogKind)
              ? previewHeight()
              : Math.round(getResources().getDisplayMetrics().heightPixels * .9f));
    }
    first.requestFocus();
    if (!dialogSwap) animateScrim(dialog, 0, .7f, 200);
    if ("details".equals(dialogKind) && !NativeUi.reducedMotion()) {
      dialogPanel.setAlpha(0);
      dialogPanel.setScaleX(.97f);
      dialogPanel.setScaleY(.97f);
      dialogPanel.setTranslationY(ui.px(24));
      dialogPanel
          .animate()
          .alpha(1)
          .scaleX(1)
          .scaleY(1)
          .translationY(0)
          .setInterpolator(new android.view.animation.DecelerateInterpolator())
          .setDuration(240)
          .start();
    } else if (dialogSwap && !NativeUi.reducedMotion()) {
      dialogPanel.setTranslationX(ui.px("apps".equals(dialogKind) ? 22 : -22));
      dialogPanel.setAlpha(0);
      dialogPanel.animate().alpha(1).translationX(0).setDuration(200).start();
    } else NativeUi.reveal(dialogPanel, ui.px(18));
  }

  private void animateScrim(Dialog target, float from, float to, long duration) {
    if (scrimAnimator != null) scrimAnimator.cancel();
    if (NativeUi.reducedMotion() || !active) {
      target.getWindow().setDimAmount(to);
      return;
    }
    scrimAnimator = android.animation.ValueAnimator.ofFloat(from, to);
    scrimAnimator.setDuration(duration);
    scrimAnimator.addUpdateListener(
        a -> {
          if (target.isShowing()) target.getWindow().setDimAmount((float) a.getAnimatedValue());
        });
    scrimAnimator.start();
  }

  private void closeDialog(boolean restore) {
    if (!restore && exitingDialog != null) {
      ++dialogGeneration;
      if (exitingPanel != null) exitingPanel.animate().cancel();
      exitingDialog.dismiss();
      exitingDialog = null;
      exitingPanel = null;
      if (scrimAnimator != null) scrimAnimator.cancel();
    }
    if (dialog == null) return;
    boolean details = "details".equals(dialogKind);
    if (details) {
      listener.onCancelDetails();
      if (detailArt != null) images.clear(detailArt);
    }
    Dialog closing = dialog;
    dialog = null;
    dialogKind = "";
    updateNavigationSelection();
    closing.setOnCancelListener(null);
    View panel = dialogPanel;
    dialogPanel = null;
    dialogScroll = null;
    refreshButton = null;
    final View returnFocus = dialogReturnFocus;
    dialogReturnFocus = null;
    final int generation = ++dialogGeneration;
    Runnable finishClose =
        () -> {
          closing.dismiss();
          if (exitingDialog == closing) {
            exitingDialog = null;
            exitingPanel = null;
          }
          if (!restore || !active || released || generation != dialogGeneration || dialog != null)
            return;
          if (returnFocus != null && returnFocus.isAttachedToWindow() && returnFocus.isFocusable())
            returnFocus.requestFocus();
          else if (searchVisible) searchInput.requestFocus();
          else focusHomeContent();
        };
    if (panel != null) panel.animate().cancel();
    if (restore && active && !released && panel != null && !NativeUi.reducedMotion()) {
      ((android.view.ViewGroup) panel).setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
      exitingDialog = closing;
      exitingPanel = panel;
      closing
          .getWindow()
          .addFlags(
              android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                  | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
      animateScrim(closing, .7f, 0, 180);
      panel
          .animate()
          .alpha(0)
          .scaleX(details ? .97f : 1)
          .scaleY(details ? .97f : 1)
          .translationY(ui.px(details ? 24 : 14))
          .setDuration(180)
          .withEndAction(finishClose)
          .start();
    } else finishClose.run();
  }

  boolean handleBack() {
    cancelRowFocus();
    hideKeyboard();
    if (exitingDialog != null) return true;
    if (dialog != null) {
      closeDialog(true);
      return true;
    }
    if (searchVisible && !searchButton.hasFocus()) {
      searchButton.requestFocus();
      return true;
    }
    if (!searchVisible && console != null && console.backToRail()) return true;
    if (!searchVisible && !homeButton.hasFocus()) {
      if (console == null) scrollHomeToHeader();
      homeButton.requestFocus();
      return true;
    }
    return false;
  }

  private void cancelRowFocus() {
    homeAdapter.cancelPendingFocus();
    searchAdapter.cancelPendingFocus();
  }

  private void scrollHomeToHeader() {
    LinearLayoutManager layout = (LinearLayoutManager) homeRows.getLayoutManager();
    if (NativeUi.reducedMotion() || layout == null || layout.findFirstVisibleItemPosition() > 3)
      homeRows.scrollToPosition(0);
    else {
      androidx.recyclerview.widget.LinearSmoothScroller scroller =
          new androidx.recyclerview.widget.LinearSmoothScroller(getContext()) {
            @Override
            protected int getVerticalSnapPreference() {
              return SNAP_TO_START;
            }

            @Override
            protected int calculateTimeForScrolling(int distance) {
              return Math.min(200, super.calculateTimeForScrolling(distance));
            }

            @Override
            protected int calculateTimeForDeceleration(int distance) {
              return Math.min(240, super.calculateTimeForDeceleration(distance));
            }
          };
      scroller.setTargetPosition(0);
      layout.startSmoothScroll(scroller);
    }
  }

  private boolean focusHomeHeader() {
    scrollHomeToHeader();
    return homeButton.requestFocus();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    if (event.getAction() == KeyEvent.ACTION_DOWN) {
      startupFocusPending = false;
      int key = event.getKeyCode();
      if (dialog == null
          && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
        int direction = key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
        View focused = findFocus();
        if (searchVisible) {
          if (searchAdapter.hasPendingFocus()
              && searchAdapter.moveVertical(direction, () -> searchInput.requestFocus()))
            return true;
          if (direction > 0 && focused == searchInput) {
            hideKeyboard();
            searchAdapter.focusFirst(() -> searchInput.requestFocus());
            return true;
          }
          if (searchAdapter.hasPendingFocus()
              || focused != null && isDescendant(searchRows, focused))
            if (searchAdapter.moveVertical(direction, () -> searchInput.requestFocus()))
              return true;
        } else {
          if (homeAdapter.hasPendingFocus()
              && homeAdapter.moveVertical(direction, this::focusHomeHeader)) return true;
          if (homeAdapter.hasPendingFocus() || focused != null && isDescendant(homeRows, focused))
            if (homeAdapter.moveVertical(direction, this::focusHomeHeader)) return true;
        }
      } else cancelRowFocus();
    }
    return super.dispatchKeyEvent(event);
  }

  @Override
  public boolean dispatchTouchEvent(android.view.MotionEvent event) {
    if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
      startupFocusPending = false;
      cancelRowFocus();
    }
    return super.dispatchTouchEvent(event);
  }
}
