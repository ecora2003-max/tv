package tv.local.applemusic;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.app.Application;
import android.content.Context;
import android.view.Gravity;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Toast;
import android.content.pm.ActivityInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;

public final class TvControls {
    private static boolean lifecycleRegistered;

    private TvControls() {}

    public static void install(Activity activity) {
        attach(activity);
        if (!lifecycleRegistered) {
            lifecycleRegistered = true;
            activity.getApplication().registerActivityLifecycleCallbacks(new ActivityCallbacks());
        }
    }

    private static void attach(Activity activity) {
        Window window = activity.getWindow();
        Window.Callback delegate = window.getCallback();
        if (delegate == null || !(window.getDecorView() instanceof ViewGroup)) return;
        if (Proxy.isProxyClass(delegate.getClass()) && Proxy.getInvocationHandler(delegate) instanceof RemoteCallback) return;
        if (activity.getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }
        Focus focus = new Focus(activity, (ViewGroup) window.getDecorView());
        window.setCallback((Window.Callback) Proxy.newProxyInstance(
                TvControls.class.getClassLoader(), new Class<?>[] {Window.Callback.class},
                new RemoteCallback(delegate, focus)));
    }

    private static final class ActivityCallbacks implements Application.ActivityLifecycleCallbacks {
        public void onActivityResumed(Activity activity) { attach(activity); }
        public void onActivityCreated(Activity activity, Bundle state) {}
        public void onActivityStarted(Activity activity) {}
        public void onActivityPaused(Activity activity) {}
        public void onActivityStopped(Activity activity) {}
        public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
        public void onActivityDestroyed(Activity activity) {}
    }

    private static final class RemoteCallback implements InvocationHandler {
        private final Window.Callback delegate;
        private final Focus focus;

        RemoteCallback(Window.Callback delegate, Focus focus) {
            this.delegate = delegate;
            this.focus = focus;
        }

        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if (name.equals("dispatchKeyEvent") && focus.onKey((KeyEvent) args[0])) return true;
            if (name.equals("dispatchTouchEvent")) focus.hide();
            try {
                return method.invoke(delegate, args);
            } catch (InvocationTargetException error) {
                throw error.getCause();
            }
        }
    }

    private enum Zone { CONTENT, SEARCH_HEADER, TOP, PLAYER }
    // IDs from the pinned 7.0.0 build, not coordinates or translated labels.
    private static final int TOP_NAV = 0x7f0a0b08, TAB_HOST = 0x7f0a0a9d,
            APP_BAR = 0x7f0a03f4, LANDING_SEARCH = 0x7f0a03f5,
            SEARCH_BAR = 0x7f0a0972, SEARCH_EDIT = 0x7f0a098a,
            SEARCH_VIEW = 0x7f0a0998, SEARCH_BODY = 0x7f0a03fe,
            SEARCH_DUMMY = 0x7f0a032b, MINI_PLAYER = 0x7f0a078c,
            MINI_PLAYER_CONTENT = 0x7f0a0790, MORE_OPTIONS = 0x7f1406fa,
            LANDING_LIST = 0x7f0a06b6, LANDING_ARTWORK = 0x7f0a097c,
            RECENT_LIST = 0x7f0a0987, RECENT_CLEAR = 0x7f0a0652,
            NEW_PLAYLIST = 0x7f140784;

    private static boolean inside(View view, View ancestor) {
        if (ancestor == null) return false;
        for (View v = view; v != null;) {
            if (v == ancestor) return true;
            ViewParent parent = v.getParent();
            v = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static Rect visibleBounds(View view) {
        Rect r = new Rect();
        if (view == null || !view.isShown() || !view.getGlobalVisibleRect(r)) return null;
        int[] screen = new int[2], window = new int[2];
        view.getLocationOnScreen(screen);
        view.getLocationInWindow(window);
        r.offset(screen[0] - window[0], screen[1] - window[1]);
        return r;
    }

    private static final class Focus {
        private static final long SCROLL_COOLDOWN_MS = 260;
        private final Activity activity;
        private final ViewGroup decor;
        private final Rect contentBounds = new Rect();
        private final Rect artworkViewport = new Rect();
        private View topNav, player, tabHost, appBar, expandedHeader, landingHeader;
        private EditText edit;
        private View marginHeader;
        private int originalMargin, extraMargin;
        private boolean imeWasVisible, pendingSearch, restoreSearchFocus;
        private long searchDeadline;
        private PopupWindow overflowPopup;
        private final FocusRing ring;
        private final Rect screen = new Rect();
        private final int[] location = new int[2];
        private final List<Target> targets = new ArrayList<>();
        private final List<Target> scrollers = new ArrayList<>();
        private final List<Target> gridTiles = new ArrayList<>();
        private final ArrayDeque<Integer> gridKeys = new ArrayDeque<>();
        private View gridRoot;
        private boolean libraryGrid;
        private GridMotion gridMotion;
        private ValueAnimator nativeGridAnimator;
        private ViewGroup genreList, recentList;
        private Rect genreOriginalClip;
        private int genreOriginalPadding, genreAppliedPadding, genreGap, genreClipTop;
        private int recentBasePadding, recentAppliedPadding, recentAnchor = Integer.MIN_VALUE;
        private final int[] recentHome = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        private int recentWidth;
        private int recentCount = -1;
        private boolean layoutChanged, genreInitialPending;
        private int genreInitialCorrections;
        private boolean categoryJump;
        private final List<Target> libraryCategories = new ArrayList<>();
        private final List<Target> libraryFirstRow = new ArrayList<>();
        private Target libraryLastCategory;
        private View libraryMemoryRoot;
        private final List<Target> topActions = new ArrayList<>();
        private String section = "", topActionSection = "";
        private long lastTopLayout;
        private final java.util.Map<String, Target> mainReturn = new java.util.HashMap<>();
        private final java.util.Map<String, Target> upperReturn = new java.util.HashMap<>();
        private final java.util.Map<String, Zone> upperReturnZone = new java.util.HashMap<>();
        private Object navModel;
        private View navModelView;
        private Target jumpingCategory;
        private RecentMotion recentMotion;
        private ValueAnimator recentAnimator;
        private final ArrayDeque<Integer> recentKeys = new ArrayDeque<>();

        private static final class RecentMotion {
            final ViewGroup list;
            final int position, direction;
            int attempts;
            RecentMotion(ViewGroup list, int position, int direction) {
                this.list = list;
                this.position = position;
                this.direction = direction;
            }
        }

        private static final class GridMotion {
            final Target origin;
            final Target container;
            final int direction;
            Target destination;
            int attempts;
            int lastTop = Integer.MIN_VALUE;
            GridMotion(Target origin, Target container, int direction, Target destination) {
                this.origin = origin;
                this.container = container;
                this.direction = direction;
                this.destination = destination;
            }
        }
        private final Runnable refreshAfterAction;
        private final Runnable longVerticalPress;
        private final EnumMap<Zone, Target> remembered = new EnumMap<>(Zone.class);
        private final HashSet<Integer> interceptedKeys = new HashSet<>();
        private Zone zone = Zone.CONTENT;
        private Target current;
        private boolean active;
        private int pendingVerticalKey = KeyEvent.KEYCODE_UNKNOWN;
        private boolean firstVerticalPress;
        private boolean verticalWasLong;
        private boolean skipConfirm;
        private long lastScroll;

        Focus(Activity activity, ViewGroup decor) {
            this.activity = activity;
            this.decor = decor;
            this.ring = new FocusRing(decor.getResources().getDisplayMetrics().density);
            this.refreshAfterAction = () -> {
                if (active && this.decor.isAttachedToWindow()) refresh(true);
            };
            this.longVerticalPress = () -> {
                if (pendingVerticalKey == KeyEvent.KEYCODE_UNKNOWN || !active
                        || !this.decor.isAttachedToWindow() || !this.decor.hasWindowFocus()) return;
                verticalWasLong = true;
                if (pendingVerticalKey == KeyEvent.KEYCODE_DPAD_UP)
                    switchZone(genreList != null && zone == Zone.CONTENT ? Zone.SEARCH_HEADER : Zone.TOP);
                else switchZone(Zone.PLAYER);
            };
            decor.getViewTreeObserver().addOnPreDrawListener(() -> {
                layoutChanged = false;
                updateSearch();
                if (!imeVisible() && !layoutChanged) updateTopActions();
                if (gridMotion != null || recentMotion != null || categoryJump) trackGridFocus();
                // A changed header margin or initial list padding requires a
                // second layout. Never draw the stale frame above the taskbar.
                if (layoutChanged) { decor.postInvalidateOnAnimation(); return false; }
                return true;
            });
        }

        private boolean imeVisible() {
            WindowInsets insets = decor.getRootWindowInsets();
            return insets != null && insets.isVisible(WindowInsets.Type.ime());
        }

        private int dp(float n) {
            return Math.round(n * decor.getResources().getDisplayMetrics().density);
        }

        private void updateSearch() {
            tabHost = decor.findViewById(TAB_HOST);
            topNav = decor.findViewById(TOP_NAV);
            appBar = decor.findViewById(APP_BAR);
            player = decor.findViewById(MINI_PLAYER);
            if (visibleBounds(player) == null) player = decor.findViewById(MINI_PLAYER_CONTENT);
            View root = tabHost != null ? tabHost : decor;
            landingHeader = root.findViewById(LANDING_SEARCH);
            if (landingHeader == null) landingHeader = decor.findViewById(LANDING_SEARCH);
            View header = root.findViewById(SEARCH_BAR);
            // Only the expanded search fragment has a separate body directly after its header.
            if (header == null || !header.isShown() || !(header.getParent() instanceof ViewGroup)
                    || ((ViewGroup) header.getParent()).findViewById(SEARCH_BODY) == null
                    || inside(header, landingHeader)) header = null;
            if (header != marginHeader) {
                if (marginHeader != null && marginHeader.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams old = (ViewGroup.MarginLayoutParams) marginHeader.getLayoutParams();
                    old.topMargin = originalMargin;
                    marginHeader.setLayoutParams(old);
                }
                marginHeader = header;
                extraMargin = 0;
                if (header != null && header.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                    originalMargin = ((ViewGroup.MarginLayoutParams) header.getLayoutParams()).topMargin;
            }
            expandedHeader = header;
            if (header != null && header.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                Rect nav = visibleBounds(topNav);
                View parent = (View) header.getParent();
                int[] xy = new int[2];
                parent.getLocationOnScreen(xy);
                int naturalTop = xy[1] + parent.getPaddingTop() + originalMargin;
                int offset = nav == null ? 0 : Math.max(0, nav.bottom + dp(4) - naturalTop);
                if (offset != extraMargin) {
                    extraMargin = offset;
                    ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) header.getLayoutParams();
                    lp.topMargin = originalMargin + offset;
                    header.setLayoutParams(lp);
                    layoutChanged = true;
                }
            }
            if (landingHeader != null && landingHeader.isShown()) {
                View landingEdit = landingHeader.findViewById(SEARCH_EDIT);
                if (landingEdit instanceof EditText) ((EditText) landingEdit).setShowSoftInputOnFocus(false);
            }
            EditText field = header == null ? null : header.findViewById(SEARCH_EDIT);
            if (field != edit) {
                edit = field;
                if (edit != null) {
                    edit.setFocusable(true);
                    edit.setFocusableInTouchMode(true);
                    edit.setShowSoftInputOnFocus(true);
                    edit.setImeOptions((edit.getImeOptions() & ~EditorInfo.IME_MASK_ACTION) | EditorInfo.IME_ACTION_SEARCH);
                    edit.setOnEditorActionListener((v, action, key) -> {
                        if (action != EditorInfo.IME_ACTION_SEARCH && action != EditorInfo.IME_ACTION_DONE
                                && action != EditorInfo.IME_ACTION_GO && action != EditorInfo.IME_ACTION_UNSPECIFIED
                                && !(key != null && key.getKeyCode() == KeyEvent.KEYCODE_ENTER)) return false;
                        if (key != null && key.getAction() != KeyEvent.ACTION_DOWN) return true;
                        submitSearch();
                        return true;
                    });
                }
            }
            boolean ime = imeVisible();
            updateSearchViewport(ime);
            if (ime && !imeWasVisible) {
                cancelGridMotion();
                if (edit != null) restoreSearchFocus = true;
                cancelVertical();
                active = false;
                draw();
            } else if (!ime && imeWasVisible && restoreSearchFocus) {
                restoreSearchFocus = false;
                if (edit != null && edit.isShown()) {
                    active = true;
                    zone = Zone.SEARCH_HEADER;
                    current = null;
                    refresh(true);
                    focusEditTarget();
                }
            }
            imeWasVisible = ime;
            if (pendingSearch && SystemClock.uptimeMillis() > searchDeadline) pendingSearch = false;
            Rect fieldBounds = visibleBounds(edit);
            Rect navBounds = visibleBounds(topNav);
            if (pendingSearch && fieldBounds != null && (navBounds == null || fieldBounds.top >= navBounds.bottom)
                    && !layoutChanged && !header.isLayoutRequested() && !edit.isLayoutRequested()) {
                pendingSearch = false;
                if (!ime) openSearchEditor();
            }
        }

        private static Rect actualBounds(View view) {
            int[] xy = new int[2];
            view.getLocationOnScreen(xy);
            return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
        }

        private void setVerticalPadding(View view, int top, int bottom) {
            if (view.getPaddingTop() != top || view.getPaddingBottom() != bottom)
                view.setPadding(view.getPaddingLeft(), top, view.getPaddingRight(), bottom);
        }

        private void resetRecentGeometry() {
            recentAnchor = Integer.MIN_VALUE;
            java.util.Arrays.fill(recentHome, Integer.MIN_VALUE);
            recentCount = -1;
        }

        // The native landing RecyclerView is drawn inside a full-window BlurTarget.
        // Constrain its actual drawing, not just the focus overlay.
        private void updateSearchViewport(boolean ime) {
            View candidate = expandedHeader == null && visibleBounds(landingHeader) != null
                    ? decor.findViewById(LANDING_LIST) : null;
            ViewGroup nextGenre = candidate instanceof ViewGroup && candidate.isShown() ? (ViewGroup) candidate : null;
            if (nextGenre != genreList) {
                if (genreList != null) {
                    genreList.setClipBounds(genreOriginalClip);
                    if (genreList.getPaddingTop() == genreAppliedPadding)
                        setVerticalPadding(genreList, genreOriginalPadding, genreList.getPaddingBottom());
                }
                genreList = nextGenre;
                genreGap = 0;
                genreClipTop = 0;
                genreInitialPending = genreList != null;
                genreInitialCorrections=0;
                if (genreList != null) {
                    genreOriginalClip = genreList.getClipBounds();
                    genreOriginalPadding = genreAppliedPadding = genreList.getPaddingTop();
                }
            }
            if (genreList != null && genreList.getHeight() > 0) {
                Rect header = visibleBounds(landingHeader);
                if (header != null) {
                    Rect first = null;
                    int gap = 0, horizontalGap = 0;
                    // Measure artwork gaps from adjacent RecyclerView rows.
                    List<Rect> artwork = new ArrayList<>();
                    collectGenreArtwork(genreList, artwork);
                    artwork.sort((a,b) -> Integer.compare(a.top,b.top));
                    for (Rect a : artwork) {
                        if (first == null || a.top < first.top) first = a;
                        for (Rect b : artwork) {
                            int verticalGap = b.top - a.bottom;
                            if (verticalGap > 0 && verticalGap <= dp(32)
                                    && Math.abs(a.centerX()-b.centerX()) < dp(8))
                                gap = gap == 0 ? verticalGap : Math.min(gap, verticalGap);
                            int sideGap = b.left - a.right;
                            if (sideGap > 0 && sideGap <= dp(32) && Math.abs(a.top-b.top) < dp(4))
                                horizontalGap = horizontalGap == 0 ? sideGap : Math.min(horizontalGap, sideGap);
                        }
                    }
                    if (gap > 0) genreGap = gap;
                    else if (genreGap == 0) genreGap = horizontalGap > 0 ? horizontalGap : dp(10);
                    int boundary = header.bottom + genreGap;
                    Rect raw = actualBounds(genreList);
                    genreClipTop = Math.max(raw.top, boundary);
                    Rect clip = new Rect(0, Math.max(0, Math.min(raw.height(), boundary - raw.top)),
                            raw.width(), raw.height());
                    if (genreOriginalClip != null) clip.intersect(genreOriginalClip);
                    if (!clip.equals(genreList.getClipBounds())) genreList.setClipBounds(clip);
                    // At the very beginning also position the first artwork at the
                    // boundary, so the gap is equally large before the first tile.
                    if (genreInitialPending && first != null && !ime && !genreList.isLayoutRequested()
                            && genreList.canScrollVertically(-1)) {
                        // Only on initial entry, return to the real first item,
                        // not to an already partially scrolled first tile.
                        genreList.scrollBy(0,-Math.max(genreList.getHeight()*8,dp(4000)));
                        layoutChanged = true;
                        genreInitialPending = false;
                        // Re-measure after the RecyclerView has settled.
                        decor.postInvalidateOnAnimation();
                        return;
                    }
                    if ((genreInitialPending || !genreList.canScrollVertically(-1)) && first != null
                            && !ime && !genreList.isLayoutRequested()) {
                        int padding = genreList.getPaddingTop();
                        if (padding != genreAppliedPadding) genreOriginalPadding = padding;
                        int corrected = Math.max(0, padding + boundary - first.top);
                        if (Math.abs(corrected - padding) > 1 && genreInitialCorrections++ < 3) {
                            genreAppliedPadding = corrected;
                            setVerticalPadding(genreList, corrected, genreList.getPaddingBottom());
                            layoutChanged = true;
                        } else genreInitialPending = false;
                    }
                }
            }
            candidate = expandedHeader != null ? decor.findViewById(RECENT_LIST) : null;
            ViewGroup nextRecent = candidate instanceof ViewGroup && candidate.isShown() ? (ViewGroup) candidate : null;
            if (nextRecent != recentList) {
                cancelRecentMotion();
                if (recentList != null && recentList.getPaddingBottom() == recentAppliedPadding)
                    setVerticalPadding(recentList, recentList.getPaddingTop(), recentBasePadding);
                recentList = nextRecent;
                resetRecentGeometry();
                if (recentList != null) {
                    recentBasePadding = recentAppliedPadding = recentList.getPaddingBottom();
                    recentWidth = recentList.getWidth();
                }
            }
            if (recentList != null && !ime && !recentList.isLayoutRequested()) {
                if (recentWidth != recentList.getWidth()) {
                    resetRecentGeometry();
                    recentWidth = recentList.getWidth();
                }
                int count = adapterCount(recentList);
                if (count >= 0 && recentCount != count) {
                    if (!recentList.canScrollVertically(-1)) resetRecentGeometry();
                    recentCount = count;
                }
                int top = actualBounds(recentList).top;
                if (!recentList.canScrollVertically(-1)) {
                    for (int pos = 1; pos <= 3; pos++) {
                        View row = attachedRow(recentList, pos);
                        if (row != null) recentHome[pos] = actualBounds(row).top - top;
                    }
                    if (recentHome[3] != Integer.MIN_VALUE) recentAnchor = recentHome[3];
                }
                if (recentAnchor != Integer.MIN_VALUE && count >= 4) {
                    View last = attachedRow(recentList, count - 1);
                    View penultimate = attachedRow(recentList, count - 2);
                    View third = attachedRow(recentList, 3);
                    int approxHeight = third != null ? third.getHeight()
                            : (recentHome[2] != Integer.MIN_VALUE ? recentHome[3]-recentHome[2] : dp(64));
                    int a = penultimate != null ? penultimate.getHeight() : approxHeight;
                    int b = last != null ? last.getHeight() : approxHeight;
                    int padding = recentList.getPaddingBottom();
                    if (padding != recentAppliedPadding) recentBasePadding = padding;
                    Rect playerBounds = visibleBounds(player);
                    int end = recentAnchor+a+b;
                    if (playerBounds != null) end = Math.min(end, playerBounds.top-top-dp(2));
                    int needed = Math.max(recentBasePadding, recentList.getHeight()-end);
                    if (padding != needed) {
                        recentAppliedPadding = needed;
                        setVerticalPadding(recentList, recentList.getPaddingTop(), needed);
                    }
                }
            }
        }

        private void collectGenreArtwork(View view, List<Rect> output) {
            if (view.getId() == LANDING_ARTWORK && view.isShown() && view.getHeight() > 0) {
                output.add(actualBounds(view)); return;
            }
            if (view instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) view;
                for (int i=0; i<g.getChildCount(); i++) collectGenreArtwork(g.getChildAt(i),output);
            }
        }

        // RecyclerView.M(View) is getChildLayoutPosition and adapter.d() is
        // getItemCount in the pinned 1614 DEX. Recent controller inserts its
        // "recently_searched_header" model at position zero.
        private static int adapterPosition(ViewGroup list, View child) {
            if (list == null || child == list || !inside(child,list)) return -1;
            while (child.getParent() != list) child = (View) child.getParent();
            try {
                return (Integer) Class.forName("androidx.recyclerview.widget.RecyclerView")
                        .getMethod("M", View.class).invoke(null, child);
            } catch (ReflectiveOperationException | RuntimeException e) { return -1; }
        }

        private static int adapterCount(ViewGroup list) {
            try {
                Method get = list.getClass().getMethod("getAdapter");
                Object adapter = get.invoke(list);
                return adapter == null ? 0 : (Integer) get.getReturnType().getMethod("d").invoke(adapter);
            } catch (ReflectiveOperationException | RuntimeException e) { return -1; }
        }

        private static View attachedRow(ViewGroup list, int position) {
            for (int i=0; i<list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (adapterPosition(list,row)==position) return row;
            }
            return null;
        }

        private String activeSection() {
            if (topNav == null) return "";
            try {
                if (navModel == null || topNav != navModelView) {
                    Object fragment = findVisibleFragment("com.apple.android.music.common.fragment.MusicContentFragment");
                    if (fragment != null) {
                        navModel = fragment.getClass().getMethod("s1").invoke(fragment);
                        navModelView = topNav;
                    }
                }
                if (navModel != null) {
                    Object selected = navModel.getClass().getMethod("getSelectedTab").invoke(navModel);
                    if (selected instanceof Enum) return ((Enum<?>)selected).name();
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
            if (expandedHeader != null || genreList != null) return "SEARCH";
            if (findLibrary() != null) return "LIBRARY";
            return section;
        }

        private int tabLabelId(String name) {
            switch (name) {
                case "HOME": return 0x7f140627;
                case "NEW": return 0x7f140786;
                case "RADIO": return 0x7f14084d;
                case "LIBRARY": return 0x7f14092e;
                case "SEARCH": return 0x7f1408ce;
                default: return 0;
            }
        }

        private boolean labelIs(Target t, int stringId) {
            if (t == null || stringId == 0 || t.label == null) return false;
            try { return activity.getString(stringId).equalsIgnoreCase(t.label.toString().trim()); }
            catch (RuntimeException ex) { return false; }
        }

        private Target activeTabTarget() {
            Target fallback = null;
            List<Target> tabs = new ArrayList<>();
            for (Target t : targets) {
                if (t.zone != Zone.TOP || !inside(t.view,topNav)) continue;
                tabs.add(t);
                if (labelIs(t,tabLabelId(section))) return t;
                if (t.selected) fallback=t;
            }
            if (fallback != null) return fallback;
            tabs.sort((a,b)->Integer.compare(a.bounds.centerX(),b.bounds.centerX()));
            int index = TopGeometry.tabIndex(section);
            if (tabs.size()==6 && index>=0) return tabs.get(index);
            return null;
        }

        private boolean isTopBubble(Target t) {
            if (inside(t.view,topNav)) return false;
            if(section.equals(topActionSection)) for (Target b : topActions) if (t.sameControl(b)) return true;
            return (labelIs(t,MORE_OPTIONS) || labelIs(t,NEW_PLAYLIST))
                    && t.bounds.width()<=dp(85) && t.bounds.height()<=dp(80)
                    && t.bounds.centerY() < screen.top+screen.height()*.16f
                    && t.bounds.centerX()>screen.centerX();
        }

        private void collectBubbleCandidates(View root, List<Target> candidates) {
            if (root == null || !root.isShown()) return;
            if (ComposeNodes.isHost(root)) {
                List<Target> other = new ArrayList<>();
                ComposeNodes.collect(root,screen,candidates,other,false);
                return;
            }
            if (root.isClickable() && root.isEnabled()) {
                Rect r = visibleBounds(root);
                if (r != null) candidates.add(new Target(root,null,0,r,null));
            }
            if (root instanceof ViewGroup) {
                ViewGroup g=(ViewGroup)root;
                for (int i=0;i<g.getChildCount();i++) collectBubbleCandidates(g.getChildAt(i),candidates);
            }
        }

        private void updateTopActions() {
            if(gridMotion!=null || recentMotion!=null || categoryJump)return;
            Rect nav = visibleBounds(topNav);
            if (nav == null || nav.width() <= 0) { topActions.clear(); return; }
            long now=SystemClock.uptimeMillis();
            if (now-lastTopLayout < 90L) return;
            lastTopLayout=now;
            String selected=activeSection();
            if (!selected.isEmpty()) section=selected;
            if (!section.equals(topActionSection)) {topActions.clear();topActionSection=section;}
            decor.getLocationOnScreen(location);
            screen.set(location[0],location[1],location[0]+decor.getWidth(),location[1]+decor.getHeight());
            List<Target> options = new ArrayList<>();
            collectBubbleCandidates(appBar,options);
            // The library embeds its app-bar buttons in the same Compose host
            // as the content. Other sections may do so as well.
            if (options.isEmpty() || "LIBRARY".equals(section)) {
                options.clear(); collectBubbleCandidates(tabHost,options);
            }
            List<Target> proposals=new ArrayList<>();
            for (Target t:options) {
                Rect r=t.bounds;
                if (inside(t.view,topNav) || r.height()>dp(80) || r.width()>dp(85)
                        || r.centerY()>nav.bottom+dp(48) || r.centerX()<nav.centerX()) continue;
                if (labelIs(t,MORE_OPTIONS) || labelIs(t,NEW_PLAYLIST) || isTopBubble(t)
                        || (inside(t.view,appBar) && r.centerX()>screen.left+screen.width()*.80f))
                    proposals.add(t);
            }
            proposals.sort((a,b)->Integer.compare(a.bounds.centerX(),b.bounds.centerX()));
            int desiredCount="LIBRARY".equals(section)?2:1;
            List<Target> chosen=new ArrayList<>();
            // Prefer verified localized content descriptions; match rightmost
            // compact action as a fallback only within the real app bar.
            for (Target t:proposals) if (labelIs(t,NEW_PLAYLIST) && desiredCount==2) {chosen.add(t);break;}
            for (int i=proposals.size()-1;i>=0;i--) {
                Target t=proposals.get(i);
                if (labelIs(t,MORE_OPTIONS)) {chosen.add(t);break;}
            }
            if (chosen.size()<desiredCount) {
                for (int i=proposals.size()-1;i>=0 && chosen.size()<desiredCount;i--) {
                    Target t=proposals.get(i);
                    if (!chosen.contains(t) && (inside(t.view,appBar) || isTopBubble(t))) chosen.add(t);
                }
            }
            chosen.sort((a,b)->Integer.compare(a.bounds.centerX(),b.bounds.centerX()));
            topActions.clear(); topActions.addAll(chosen);
            if (chosen.isEmpty()) return;
            int gap=dp(10);
            if (chosen.size()==2) {
                int measured=chosen.get(1).bounds.left-chosen.get(0).bounds.right;
                if(measured>=dp(4) && measured<=dp(40)) gap=measured;
            }
            int[] widths=new int[chosen.size()];
            for(int i=0;i<widths.length;i++) widths[i]=chosen.get(i).bounds.width();
            int[] positions=TopGeometry.bubbleLefts(nav.right,screen.right-dp(6),gap,widths);
            for(int i=0;i<chosen.size();i++){
                Target t=chosen.get(i);
                int dx=positions[i]-t.bounds.left, dy=nav.centerY()-t.bounds.centerY();
                if(Math.abs(dx)<=1 && Math.abs(dy)<=1) continue;
                boolean changed;
                if(t.provider==null) {
                    t.view.setTranslationX(t.view.getTranslationX()+dx);
                    t.view.setTranslationY(t.view.getTranslationY()+dy);
                    changed=true;
                } else changed=ComposeNodes.relocateBubble(t.view,t.id,t.bounds,dx,dy);
                if(changed) {
                    // Relocation changes actual Compose layout; defer target
                    // refresh until it has laid out, not a synthetic click proxy.
                    decor.postInvalidateOnAnimation();
                    if(active) scheduleRefresh();
                }
            }
        }

        private void focusEditTarget() {
            for (Target target : targets) {
                if (target.view == edit && target.zone == Zone.SEARCH_HEADER) {
                    current = target;
                    draw();
                    break;
                }
            }
        }

        private InputMethodManager keyboard() {
            return (InputMethodManager) decor.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        }

        private void openSearchEditor() {
            EditText field = edit;
            if (field == null || !field.isShown()) return;
            field.requestFocus();
            restoreSearchFocus = true;
            active = false;
            draw();
            field.post(() -> {
                if (field == edit && field.isShown() && field.hasFocus()) keyboard().showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            });
        }

        private void submitSearch() {
            if (edit == null) return;
            View search = expandedHeader.findViewById(SEARCH_VIEW);
            try {
                if (search != null && edit.getText().toString().trim().length() > 0) {
                    // Native SearchView submission; preserves results, history and validation.
                    Method submit = search.getClass().getMethod("r");
                    submit.invoke(search);
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                android.util.Log.e("AppleMusicTvFocus", "Native search submission failed", ex);
                Toast.makeText(activity, "Suche konnte nicht gestartet werden", Toast.LENGTH_SHORT).show();
            }
            keyboard().hideSoftInputFromWindow(edit.getWindowToken(), 0);
            restoreSearchFocus = true;
            if (!imeVisible()) {
                active = true;
                zone = Zone.SEARCH_HEADER;
                current = null;
                refresh(true);
                focusEditTarget();
            }
        }

        private void activateCurrent() {
            Target selected = current;
            if (selected == null) return;
            if (edit != null && selected.view == edit) {
                openSearchEditor();
                return;
            }
            if (expandedHeader == null && (inside(selected.view, landingHeader)
                    || selected.view.getId() == SEARCH_DUMMY)) {
                // Let the native click navigate first; do not open the landing field.
                pendingSearch = true;
                searchDeadline = SystemClock.uptimeMillis() + 3500;
                View dummy = landingHeader == null ? null : landingHeader.findViewById(SEARCH_DUMMY);
                if (dummy != null && dummy.isShown() && dummy.isClickable() && dummy.performClick()) return;
            }
            if (selected.zone == Zone.TOP && isOverflow(selected)) {
                Object fragment = findLibrary();
                if (fragment != null) {
                    showLibraryMenu(selected, fragment);
                    return;
                }
            }
            selected.activate(AccessibilityNodeInfo.ACTION_CLICK);
        }

        private boolean isOverflow(Target target) {
            if (target.provider == null) {
                try {
                    String name = target.view.getResources().getResourceEntryName(target.view.getId());
                    if ("action_overflow".equals(name) || "more_options".equals(name)) return true;
                } catch (RuntimeException ignored) {}
            }
            if(labelIs(target,NEW_PLAYLIST))return false;
            if("LIBRARY".equals(section) && topActions.size()==2 && target.sameControl(topActions.get(1)))return true;
            CharSequence label = target.label;
            String more = activity.getString(MORE_OPTIONS);
            if (label != null && more.equalsIgnoreCase(label.toString().trim())) return true;
            // The original library overflow is the rightmost compact top action.
            if (label == null && target.bounds.centerX() >= screen.left + screen.width() * .90f
                    && target.bounds.width() <= dp(80) && target.bounds.height() <= dp(80)) {
                for (Target other : targets) {
                    if (other.zone == Zone.TOP && other.bounds.centerX() > target.bounds.centerX()) return false;
                }
                return true;
            }
            return false;
        }

        private Object findLibrary() {
            return findVisibleFragment("com.apple.android.music.library3.LibraryComposeContentFragment");
        }

        private Object findVisibleFragment(String name) {
            try {
                Object manager = activity.getClass().getMethod("M").invoke(activity);
                return findVisibleFragment(manager, name, 0);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                android.util.Log.d("AppleMusicTvFocus", "Fragment not available", ex);
                return null;
            }
        }

        private Object findVisibleFragment(Object manager, String name, int depth) throws ReflectiveOperationException {
            if (manager == null || depth > 10) return null;
            Field field = null;
            for (Class<?> c = manager.getClass(); c != null && field == null; c = c.getSuperclass()) {
                try { field = c.getDeclaredField("c"); } catch (NoSuchFieldException ignored) {}
            }
            if (field == null) return null;
            field.setAccessible(true);
            Object store = field.get(manager);
            if (store == null) return null;
            Method added = store.getClass().getMethod("f");
            Object result = added.invoke(store);
            if (!(result instanceof List)) return null;
            for (Object fragment : (List<?>) result) {
                if (fragment == null) continue;
                Class<?> cls = fragment.getClass();
                Object view = cls.getMethod("getView").invoke(fragment);
                if (!(view instanceof View) || !((View) view).isShown()
                        || Boolean.TRUE.equals(cls.getMethod("isHidden").invoke(fragment))) continue;
                if (cls.getName().equals(name)) return fragment;
                Object child = findVisibleFragment(cls.getMethod("getChildFragmentManager").invoke(fragment), name, depth + 1);
                if (child != null) return child;
            }
            return null;
        }

        private View findGridRoot() {
            Object fragment = findVisibleFragment("com.apple.android.music.search.fragments.activityfragment.SearchLandingFragment");
            libraryGrid = fragment == null;
            if (fragment == null) fragment = findLibrary();
            if (fragment == null) return null;
            try {
                Object view = fragment.getClass().getMethod("getView").invoke(fragment);
                return view instanceof View && ((View) view).isShown() ? (View) view : null;
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return null;
            }
        }

        private void reloadLibrary(Object fragment) {
            try {
                Object action = Class.forName("N5.A").getConstructor(Object.class, int.class).newInstance(fragment, 2);
                action.getClass().getMethod("invoke").invoke(action);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                android.util.Log.e("AppleMusicTvFocus", "Library refresh failed", ex);
                Toast.makeText(activity, "Mediathek konnte nicht aktualisiert werden", Toast.LENGTH_SHORT).show();
            }
            scheduleRefresh();
        }

        private void showLibraryMenu(Target original, Object fragment) {
            LinearLayout menu = new LinearLayout(activity);
            menu.setOrientation(LinearLayout.VERTICAL);
            menu.setPadding(dp(8), dp(8), dp(8), dp(8));
            menu.setBackgroundColor(0xff22262d);
            Button refresh = new Button(activity);
            refresh.setText("Aktualisieren");
            Button more = new Button(activity);
            more.setText("Weitere Optionen");
            menu.addView(refresh);
            menu.addView(more);
            PopupWindow popup = new PopupWindow(menu, dp(250), ViewGroup.LayoutParams.WRAP_CONTENT, true);
            popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff22262d));
            popup.setOutsideTouchable(true);
            popup.setElevation(dp(8));
            overflowPopup = popup;
            popup.setOnDismissListener(() -> { overflowPopup = null; scheduleRefresh(); });
            refresh.setOnClickListener(v -> { popup.dismiss(); reloadLibrary(fragment); });
            more.setOnClickListener(v -> { popup.dismiss(); original.activate(AccessibilityNodeInfo.ACTION_CLICK); });
            popup.showAtLocation(decor, Gravity.TOP | Gravity.RIGHT,
                    Math.max(dp(8), screen.right - original.bounds.right),
                    Math.max(dp(8), original.bounds.bottom - screen.top + dp(4)));
            refresh.requestFocus();
        }

        boolean onKey(KeyEvent event) {
            final int key = event.getKeyCode();
            if (overflowPopup != null && overflowPopup.isShowing()) return false;
            if (imeVisible()) {
                interceptedKeys.remove(key);
                cancelVertical();
                active = false;
                draw();
                return false;
            }
            if (key == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_DOWN) {
                cancelGridMotion();
                cancelVertical();
                if (active) scheduleRefresh();
                return false;
            }
            final boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
            final boolean horizontal = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
            final boolean confirm = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                    || key == KeyEvent.KEYCODE_NUMPAD_ENTER || key == KeyEvent.KEYCODE_BUTTON_A;
            final boolean page = key == KeyEvent.KEYCODE_PAGE_UP || key == KeyEvent.KEYCODE_PAGE_DOWN;
            if (!(vertical || horizontal || confirm || page)) return false;

            if (event.getAction() == KeyEvent.ACTION_UP && interceptedKeys.remove(key)) {
                if (vertical && key == pendingVerticalKey) {
                    if (!event.isCanceled() && !verticalWasLong
                            && event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
                        longVerticalPress.run();
                    }
                    boolean move = !event.isCanceled() && !verticalWasLong && !firstVerticalPress;
                    cancelVertical();
                    if (move) shortVertical(key);
                } else if (confirm && !skipConfirm && !event.isCanceled() && refresh(false)) {
                    activateCurrent();
                    scheduleRefresh();
                }
                return true;
            }
            if (event.getAction() != KeyEvent.ACTION_DOWN || decor.getWidth() == 0 || decor.getHeight() == 0) return false;
            if (vertical && interceptedKeys.contains(key) && event.getRepeatCount() > 0) return true;

            boolean hadFocus = current != null && active;
            active = true;
            if (!refresh(true)) return false;
            interceptedKeys.add(key);
            if (vertical) {
                if (event.getRepeatCount() == 0) {
                    cancelVertical();
                    pendingVerticalKey = key;
                    firstVerticalPress = !hadFocus;
                    verticalWasLong = false;
                    decor.postDelayed(longVerticalPress, ViewConfiguration.getLongPressTimeout());
                }
                return true;
            }
            cancelVertical();
            cancelGridMotion();
            if (confirm) {
                if (event.getRepeatCount() == 0) skipConfirm = !hadFocus;
                if (event.isLongPress() && current.has(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                    skipConfirm = current.activate(AccessibilityNodeInfo.ACTION_LONG_CLICK);
                    scheduleRefresh();
                }
                return true;
            }
            if (!hadFocus) return true;
            if (page) {
                if (zone == Zone.CONTENT) {
                    scroll(key == KeyEvent.KEYCODE_PAGE_UP ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
                }
            } else {
                moveWithinZone(key);
            }
            return true;
        }

        private void cancelVertical() {
            decor.removeCallbacks(longVerticalPress);
            pendingVerticalKey = KeyEvent.KEYCODE_UNKNOWN;
        }

        private void shortVertical(int key) {
            if (recentMotion != null) {
                if (recentKeys.size() < 4) recentKeys.addLast(key);
                return;
            }
            if (gridMotion != null || categoryJump) {
                if (gridKeys.size() < 4) gridKeys.addLast(key);
                return;
            }
            if (!refresh(true)) return;
            if (zone == Zone.TOP && key == KeyEvent.KEYCODE_DPAD_DOWN) {
                returnFromTop();
                return;
            }
            if (zone == Zone.SEARCH_HEADER && key == KeyEvent.KEYCODE_DPAD_UP) {
                switchZone(Zone.TOP);
                return;
            }
            if (zone == Zone.SEARCH_HEADER && key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if(recentList!=null) {
                    Target clear=recentClear();
                    if(clear!=null){select(Zone.CONTENT,clear);return;}
                }
                switchZone(Zone.CONTENT);
                return;
            }
            if (zone == Zone.PLAYER && key == KeyEvent.KEYCODE_DPAD_UP) {
                switchZone(Zone.CONTENT);
                return;
            }
            moveWithinZone(key);
        }

        private void moveWithinZone(int key) {
            boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
            if (!vertical && zone == Zone.TOP && moveTopHorizontally(key)) return;
            if (vertical && zone == Zone.CONTENT && startRecentStep(key)) return;
            if (vertical && zone == Zone.CONTENT && startGridStep(key)) return;
            Target next = inDirection(current.bounds, key);
            if (next != null) {
                current = next;
                draw();
                // Entering the first row also aligns it, for example from a library category.
                if (vertical && zone == Zone.CONTENT && isGridTile(next)) {
                    Target container = gridContainer(next);
                    if (container != null) beginAlignment(next, container, key);
                }
            } else if (zone == Zone.CONTENT) {
                if (key==KeyEvent.KEYCODE_DPAD_UP && atMainTop()) {
                    switchZone(genreList!=null || expandedHeader!=null ? Zone.SEARCH_HEADER : Zone.TOP);
                } else scroll(key);
            }
        }

        private boolean atMainTop() {
            if(current==null) return false;
            for(Target container:scrollers) {
                if(container.provider==null && inside(current.view,container.view)) {
                    if(container.view.canScrollVertically(-1)) return false;
                } else if(container.provider!=null && current.view==container.view
                        && Rect.intersects(container.rawBounds,current.rawBounds)
                        && ComposeNodes.canScrollDirection(container.view,container.id,-1)) return false;
            }
            return true;
        }

        private boolean moveTopHorizontally(int key) {
            List<Target> ordered=new ArrayList<>();
            for(Target t:targets) if(t.zone==Zone.TOP && (inside(t.view,topNav) || isTopBubble(t))) ordered.add(t);
            ordered.sort((a,b)->Integer.compare(a.bounds.centerX(),b.bounds.centerX()));
            for(int i=0;i<ordered.size();i++) if(ordered.get(i).sameControl(current)) {
                int next=i+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
                if(next>=0 && next<ordered.size()) {current=ordered.get(next);draw();}
                return true;
            }
            return false;
        }

        private Target recentClear() {
            for(Target t:targets) if(t.view.getId()==RECENT_CLEAR && inside(t.view,recentList)) return t;
            return null;
        }

        private boolean isRecentRow(Target item) {
            return item != null && recentList != null && item.provider == null
                    && inside(item.view, recentList) && item.rawBounds.width() >= screen.width() * .55f
                    && adapterPosition(recentList, item.view) >= 1;
        }

        private final List<Target> recentRows = new ArrayList<>();

        private Target recentTarget(int position) {
            Target best = null;
            for (Target item : recentRows) {
                if (adapterPosition(recentList, item.view) == position
                        && (best == null || item.rawBounds.width() > best.rawBounds.width())) best = item;
            }
            return best;
        }

        private boolean startRecentStep(int direction) {
            if (recentList == null || current == null || !inside(current.view,recentList)) return false;
            int position = adapterPosition(recentList,current.view), count = adapterCount(recentList);
            if (position < 0 || count < 0) return false;
            if (position == 0 && direction == KeyEvent.KEYCODE_DPAD_UP) {
                switchZone(Zone.SEARCH_HEADER);
                return true;
            }
            if (position == 1 && direction == KeyEvent.KEYCODE_DPAD_UP) {
                Target clear=recentClear();
                if(clear!=null) {current=clear;draw();}
                else switchZone(Zone.SEARCH_HEADER);
                return true;
            }
            int next = direction == KeyEvent.KEYCODE_DPAD_DOWN ? Math.max(1,position+1) : position-1;
            if (next < 1 || next >= count) return true;
            RecentMotion motion = new RecentMotion(recentList,next,direction);
            recentMotion = motion;
            findRecentDestination(motion);
            return true;
        }

        private void findRecentDestination(RecentMotion motion) {
            if (recentMotion != motion || motion.list != recentList || !active || zone != Zone.CONTENT) return;
            Target tile = recentTarget(motion.position);
            if (tile != null) {
                current = tile;
                draw();
                decor.postOnAnimation(() -> decor.postDelayed(() -> alignRecent(motion),80L));
                return;
            }
            int sign = motion.direction == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
            if (motion.attempts++ >= 6 || !recentList.canScrollVertically(sign)) {
                finishRecentMotion(motion); return;
            }
            recentList.scrollBy(0,sign*Math.max(dp(20),current.rawBounds.height()/2));
            decor.postDelayed(() -> {
                if (recentMotion == motion) { if (refresh(true)) findRecentDestination(motion); else finishRecentMotion(motion); }
            },50L);
        }

        private void alignRecent(RecentMotion motion) {
            if (recentMotion != motion || motion.list != recentList || !active || zone != Zone.CONTENT) return;
            Target tile = recentTarget(motion.position);
            View row = attachedRow(recentList,motion.position);
            if (tile == null || row == null) { finishRecentMotion(motion); return; }
            current = tile;
            Rect rowBounds = actualBounds(row);
            int position = motion.position, count = adapterCount(recentList);
            int listTop = actualBounds(recentList).top;
            int previousHeight = row.getHeight();
            View previous = attachedRow(recentList,position-1);
            if (previous != null) previousHeight = previous.getHeight();
            int desired = RecentGeometry.targetTop(position,count,recentHome,recentAnchor,previousHeight);
            if (desired == Integer.MIN_VALUE) {
                // If touch scrolling entered the history below the first rows,
                // use the normal one-row reveal until the original slot is measured.
                if (position <= 3 && recentList.canScrollVertically(-1))
                    desired = recentList.getPaddingTop();
                else { finishRecentMotion(motion); return; }
            }
            // For the final entry, only compensate if it would be obscured
            // by the floating player; it normally remains one slot below.
            Rect bottom = visibleBounds(player);
            if (bottom != null) {
                int availableEnd = bottom.top-listTop-dp(2);
                // Make room for the final row while aligning the penultimate,
                // not on the subsequent keypress to the final row.
                View next = attachedRow(recentList,position+1);
                int nextHeight = next == null ? rowBounds.height() : next.getHeight();
                desired = RecentGeometry.fitEnd(desired,position,count,rowBounds.height(),
                        nextHeight,availableEnd);
            }
            int delta = rowBounds.top-listTop-desired;
            if (Math.abs(delta)<=2 || motion.attempts++>=6
                    || !recentList.canScrollVertically(delta>0?1:-1)) {
                finishRecentMotion(motion); return;
            }
            recentAnimator = ValueAnimator.ofInt(0,delta);
            recentAnimator.setDuration(170L);
            recentAnimator.setInterpolator(new DecelerateInterpolator());
            final int[] offset = {0};
            recentAnimator.addUpdateListener(value -> {
                if (recentMotion != motion || recentList != motion.list) return;
                int next = (Integer) value.getAnimatedValue();
                recentList.scrollBy(0,next-offset[0]);
                offset[0]=next;
            });
            recentAnimator.start();
            decor.postDelayed(() -> {
                if (recentMotion == motion) { if (refresh(true)) alignRecent(motion); else finishRecentMotion(motion); }
            },220L);
        }

        private void finishRecentMotion(RecentMotion motion) {
            if (recentMotion != motion) return;
            recentMotion = null;
            if (recentAnimator != null) { recentAnimator.cancel(); recentAnimator=null; }
            draw();
            Integer next = recentKeys.pollFirst();
            if (next != null) decor.post(() -> { if(active && zone==Zone.CONTENT) shortVertical(next); });
        }

        private void cancelRecentMotion() {
            recentMotion=null;
            if (recentAnimator != null) { recentAnimator.cancel(); recentAnimator=null; }
            recentKeys.clear();
        }

        private boolean isGridTile(Target item) {
            return item != null && gridRoot != null && inside(item.view, gridRoot)
                    && item.zone == Zone.CONTENT
                    && (libraryGrid || (genreList != null && inside(item.view,genreList)))
                    && GridGeometry.isTile(screen, item.rawBounds);
        }

        private Target gridContainer(Target tile) {
            Target best = null;
            for (Target item : scrollers) {
                if (item.provider == null) {
                    if (!inside(tile.view, item.view) || !item.canScrollVertically()) continue;
                } else {
                    if (tile.view != item.view || !Rect.intersects(item.rawBounds, tile.rawBounds)
                            || !ComposeNodes.hasVerticalScroll(item.view, item.id)) continue;
                }
                if (best == null || item.area() < best.area()) best = item;
            }
            return best;
        }

        private Target nextTileRow(Target origin, int direction, Target container) {
            final boolean forward = direction == KeyEvent.KEYCODE_DPAD_DOWN;
            final int tolerance = Math.max(dp(10), Math.round(screen.height() * .018f));
            List<Target> candidates = new ArrayList<>();
            List<Rect> geometry = new ArrayList<>();
            for (Target item : gridTiles) {
                if (item.sameControl(origin)) continue;
                if (container.provider == null && !inside(item.view, container.view)) continue;
                if (container.provider != null && (item.view != container.view
                        || !Rect.intersects(item.rawBounds, container.rawBounds))) continue;
                candidates.add(item);
                geometry.add(item.rawBounds);
            }
            int selected = GridGeometry.nextRow(origin.rawBounds, geometry, forward, tolerance);
            return selected < 0 ? null : candidates.get(selected);
        }

        private boolean startGridStep(int direction) {
            if (!isGridTile(current)) return false;
            Target container = gridContainer(current);
            if (container == null) {
                if (genreList!=null && inside(current.view,genreList)) {
                    Target next=nextTileWithoutContainer(current,direction);
                    if(next!=null){current=next;draw();}
                    else if(direction==KeyEvent.KEYCODE_DPAD_UP) switchZone(Zone.SEARCH_HEADER);
                    return true;
                }
                return false;
            }
            Target next = nextTileRow(current, direction, container);
            if (next == null && direction==KeyEvent.KEYCODE_DPAD_UP && libraryGrid) {
                Target category=precedingCategory(current);
                if(category!=null){jumpLibraryTop(category,container);return true;}
            }
            if (next == null && genreList != null && inside(current.view,genreList)) {
                int pos=adapterPosition(genreList,current.view), count=adapterCount(genreList);
                int sign=direction==KeyEvent.KEYCODE_DPAD_DOWN?1:-1;
                if(sign>0) {
                    boolean finalRow=pos>=0 && count>0 && pos==count-1;
                    for(Target t:gridTiles) if(Math.abs(t.rawBounds.top-current.rawBounds.top)<=dp(10)
                            && count>0 && adapterPosition(genreList,t.view)==count-1)finalRow=true;
                    if(finalRow || !genreList.canScrollVertically(1))return true;
                }
                if(sign<0 && !genreList.canScrollVertically(-1)) {switchZone(Zone.SEARCH_HEADER);return true;}
            }
            if (next == null && container.provider!=null && !ComposeNodes.canScrollDirection(container.view,container.id,
                    direction==KeyEvent.KEYCODE_DPAD_DOWN?1:-1)) return true;
            if (next != null) {
                beginAlignment(next, container, direction);
                return true;
            }
            // The next lazy grid row might not yet be composed/attached. Reveal it in
            // small steps without jumping a viewport or skipping an entire row.
            GridMotion motion = new GridMotion(current, container, direction, null);
            gridMotion = motion;
            seekGridRow(motion);
            return true;
        }

        private Target nextTileWithoutContainer(Target origin,int direction) {
            List<Rect> rects=new ArrayList<>();
            List<Target> rows=new ArrayList<>();
            for(Target t:gridTiles) if(!t.sameControl(origin)){rows.add(t);rects.add(t.rawBounds);}
            int i=GridGeometry.nextRow(origin.rawBounds,rects,direction==KeyEvent.KEYCODE_DPAD_DOWN,dp(10));
            return i<0?null:rows.get(i);
        }

        private Target precedingCategory(Target tile) {
            Target result=null;
            for(Target c:libraryCategories) {
                if(c.view!=tile.view || c.rawBounds.top>=tile.rawBounds.top) continue;
                if(result==null || c.rawBounds.top>result.rawBounds.top) result=c;
            }
            if(result==null && libraryLastCategory!=null) {
                for(Target t:libraryFirstRow) {
                    if(t.sameControl(tile) || (t.view==tile.view && t.label!=null && tile.label!=null
                            && t.label.toString().contentEquals(tile.label)))return libraryLastCategory;
                }
            }
            return result;
        }

        private void jumpLibraryTop(Target category,Target container) {
            // Select last category first, then use the native scroll-to-top
            // action once instead of repeatedly seeking or centering a tile.
            current=category; jumpingCategory=category; categoryJump=true;
            draw();
            decor.postOnAnimation(()->decor.postDelayed(()->{
                if(!categoryJump || !active || zone!=Zone.CONTENT)return;
                boolean scrolled=false;
                Object library=findLibrary();
                try {
                    if(library!=null){library.getClass().getMethod("scrollToTop").invoke(library);scrolled=true;}
                } catch(ReflectiveOperationException|RuntimeException ignored){}
                if(!scrolled && container.provider!=null)
                    scrolled=ComposeNodes.scrollToStart(container.view,container.id);
                if(!scrolled && container.provider==null) container.view.scrollBy(0,-screen.height()*20);
                decor.postDelayed(()->{
                    if(!categoryJump)return;
                    refresh(true);
                    Target last=null;
                    for(Target t:libraryCategories) {
                        if(jumpingCategory!=null && t.sameControl(jumpingCategory)){last=t;break;}
                        if(last==null || t.rawBounds.top>last.rawBounds.top)last=t;
                    }
                    if(last!=null) current=last;
                    categoryJump=false;jumpingCategory=null;draw();
                    Integer next=gridKeys.pollFirst();
                    if(next!=null)decor.post(()->shortVertical(next));
                },400L);
            },80L));
        }

        private Target liveTile(Target previous) {
            for (Target item : gridTiles) if (item.sameControl(previous)) return item;
            return null;
        }

        private Target liveContainer(Target previous) {
            for (Target item : scrollers) if (item.sameControl(previous)) return item;
            return null;
        }

        private void seekGridRow(GridMotion motion) {
            if (motion != gridMotion || zone != Zone.CONTENT || !active) return;
            Target anchor = liveTile(motion.origin);
            Target container = liveContainer(motion.container);
            if (anchor == null || container == null) { finishGridMotion(motion); return; }
            current = anchor;
            Target next = nextTileRow(anchor, motion.direction, container);
            if (next == null && libraryGrid && motion.direction==KeyEvent.KEYCODE_DPAD_UP) {
                Target category=precedingCategory(anchor);
                if(category!=null){gridMotion=null;jumpLibraryTop(category,container);return;}
            }
            if (next != null) {
                motion.destination = next;
                motion.attempts = 0;
                motion.lastTop = Integer.MIN_VALUE;
                showGridDestination(motion);
                return;
            }
            int sign = motion.direction == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
            if (genreList!=null && inside(anchor.view,genreList)) {
                int pos=adapterPosition(genreList,anchor.view), count=adapterCount(genreList);
                if(sign>0 && (pos>=0 && count>0 && pos==count-1 || !genreList.canScrollVertically(1))) {
                    finishGridMotion(motion);return;
                }
                if(sign<0 && !genreList.canScrollVertically(-1)){
                    finishGridMotion(motion);switchZone(Zone.SEARCH_HEADER);return;
                }
            }
            if (motion.attempts >= 4 || (motion.attempts > 0 && anchor.rawBounds.top == motion.lastTop)) {
                atGridBoundary(motion);
                return;
            }
            motion.lastTop = anchor.rawBounds.top;
            motion.attempts++;
            int step = sign * Math.max(dp(24), Math.min(anchor.rawBounds.height() / 2, contentBounds.height() / 3));
            if (!container.scrollPixels(step)) { atGridBoundary(motion); return; }
            afterGridScroll(motion, () -> seekGridRow(motion));
        }

        private void atGridBoundary(GridMotion motion) {
            // Moving up from the first grid row may still reach the category list
            // within the main content, without leaving it for the taskbar.
            if (motion.direction == KeyEvent.KEYCODE_DPAD_UP && current != null) {
                Target category=libraryGrid?precedingCategory(current):null;
                if(category!=null){gridMotion=null;jumpLibraryTop(category,motion.container);return;}
                if(genreList!=null){finishGridMotion(motion);switchZone(Zone.SEARCH_HEADER);return;}
            }
            finishGridMotion(motion);
        }

        private void beginAlignment(Target tile, Target container, int direction) {
            GridMotion motion = new GridMotion(tile, container, direction, tile);
            gridMotion = motion;
            showGridDestination(motion);
        }

        private void showGridDestination(GridMotion motion) {
            Target tile = liveTile(motion.destination);
            if (gridMotion != motion || tile == null) {
                finishGridMotion(motion);
                return;
            }
            current = tile;
            draw();
            // The destination receives its focus ring first. Only after a visible
            // frame (and a small perceptible pause) does the content start moving.
            decor.postOnAnimation(() -> decor.postDelayed(() -> {
                if (gridMotion == motion && active && zone == Zone.CONTENT) alignGridTile(motion);
            }, 80L));
        }

        private Rect tileArtwork(Target tile) {
            if (tile.provider == null) {
                // Search landing uses a full-bleed CustomImageView with a text overlay.
                // The explicit image ID is from search_landing_tile.xml in build 1614.
                View image = tile.view.findViewById(0x7f0a097c);
                if (image == null && tile.view instanceof ImageView) image = tile.view;
                if (image != null && image.getWidth() > 0 && image.getHeight() > 0) {
                    int[] xy = new int[2];
                    image.getLocationOnScreen(xy);
                    return new Rect(xy[0], xy[1], xy[0] + image.getWidth(), xy[1] + image.getHeight());
                }
            } else if (libraryGrid) {
                // Measure the full-width square artwork layout child, even when its
                // accessibility semantics are merged into the album card.
                Rect image = ComposeNodes.artworkBounds(tile.view, tile.id, tile.rawBounds);
                if (image != null) return image;
            }
            return GridGeometry.artworkFallback(tile.rawBounds, libraryGrid);
        }

        private void alignGridTile(GridMotion motion) {
            if (motion != gridMotion || zone != Zone.CONTENT || !active) return;
            Target tile = liveTile(motion.destination);
            Target container = liveContainer(motion.container);
            if (tile == null || container == null) { finishGridMotion(motion); return; }
            current = tile;
            draw();
            // Positive scroll moves content upwards. Use only the image,
            // excluding the text below it, and the actual gap between the bars.
            Rect artwork = tileArtwork(tile);
            int delta = GridGeometry.alignmentDelta(artworkViewport, artwork);
            if (inside(tile.view,genreList) && genreClipTop > 0)
                delta = Math.min(delta, artwork.top-genreClipTop);
            if (Math.abs(delta) <= 2 || motion.attempts >= 4
                    || (motion.attempts > 0 && tile.rawBounds.top == motion.lastTop)) {
                finishGridMotion(motion);
                return;
            }
            motion.lastTop = tile.rawBounds.top;
            motion.attempts++;
            if (!animateGridScroll(motion, container, delta)) { finishGridMotion(motion); return; }
            afterGridScroll(motion, () -> alignGridTile(motion));
        }

        private boolean animateGridScroll(GridMotion motion, Target container, int delta) {
            // Compose's scroll callback already animates. For the native genre
            // RecyclerView, animate scrollBy rather than teleporting the content.
            if (container.provider != null) return container.scrollPixels(delta);
            if (!container.view.canScrollVertically(delta > 0 ? 1 : -1)) return false;
            if (nativeGridAnimator != null) nativeGridAnimator.cancel();
            ValueAnimator animator = ValueAnimator.ofInt(0, delta);
            nativeGridAnimator = animator;
            animator.setDuration(170L);
            animator.setInterpolator(new DecelerateInterpolator());
            final int[] previous = {0};
            animator.addUpdateListener(value -> {
                if (gridMotion != motion || !active || zone != Zone.CONTENT) return;
                int offset = (Integer) value.getAnimatedValue();
                int step = offset - previous[0];
                if (step != 0) container.view.scrollBy(0, step);
                previous[0] = offset;
            });
            animator.start();
            return true;
        }

        private void afterGridScroll(GridMotion motion, Runnable continuation) {
            // Compose launches an asynchronous scroll; native RecyclerView scrolls
            // immediately. Wait for the layout and measure the result, then correct
            // any remaining pixel error instead of assuming a fixed row height.
            decor.postDelayed(() -> {
                if (gridMotion != motion) return;
                if (!active || zone != Zone.CONTENT || !decor.hasWindowFocus()) { cancelGridMotion(); return; }
                if (!refresh(true) || gridRoot == null) { cancelGridMotion(); return; }
                continuation.run();
            }, motion.container.provider == null ? 220L : 350L);
        }

        private void trackGridFocus() {
            if (current == null || current.zone != Zone.CONTENT) return;
            Rect bounds;
            Rect raw;
            try {
                bounds = current.liveBounds();
                raw = current.liveRawBounds();
            } catch (RuntimeException ex) { bounds = null; raw = null; }
            boolean rawChanged = raw != null && !current.rawBounds.equals(raw);
            if (raw != null) current.rawBounds.set(raw);
            Rect viewport = new Rect(contentBounds);
            if (inside(current.view,genreList) && genreClipTop>0)
                viewport.top = Math.max(viewport.top,genreClipTop);
            if (bounds == null || !bounds.intersect(viewport)) {
                if (ring.getCallback() != null) decor.getOverlay().remove(ring);
                return;
            }
            if (rawChanged || !current.bounds.equals(bounds) || ring.getCallback() == null) {
                current.bounds.set(bounds);
                draw();
            }
        }

        private void finishGridMotion(GridMotion motion) {
            if (gridMotion != motion) return;
            gridMotion = null;
            if (nativeGridAnimator != null) {
                nativeGridAnimator.cancel();
                nativeGridAnimator = null;
            }
            draw();
            Integer next = gridKeys.pollFirst();
            if (next != null) decor.post(() -> { if (active && zone == Zone.CONTENT) shortVertical(next); });
        }

        private void cancelGridMotion() {
            cancelRecentMotion();
            categoryJump=false;jumpingCategory=null;
            gridMotion = null;
            if (nativeGridAnimator != null) {
                nativeGridAnimator.cancel();
                nativeGridAnimator = null;
            }
            gridKeys.clear();
        }

        private Target findRemembered(Zone destination,Target rememberedTarget) {
            if(rememberedTarget==null)return null;
            for(Target t:targets)
                if(t.zone==destination && t.sameControl(rememberedTarget))return t;
            // Compose can recreate semantics IDs on a layout pass. Use a
            // matching label as a secondary identity, not a geometric jump.
            if(rememberedTarget.label!=null) {
                Target best=null;
                for(Target t:targets) if(t.zone==destination && t.view==rememberedTarget.view
                        && t.label!=null && rememberedTarget.label.toString().contentEquals(t.label)) {
                    if(best==null || Math.abs(t.bounds.centerY()-rememberedTarget.bounds.centerY())<
                            Math.abs(best.bounds.centerY()-rememberedTarget.bounds.centerY()))best=t;
                }
                return best;
            }
            return null;
        }

        private Target searchHeaderTarget() {
            if(edit!=null) for(Target t:targets) if(t.view==edit)return t;
            if(genreList!=null) {
                Target best=null;
                for(Target t:targets) if(t.zone==Zone.SEARCH_HEADER && inside(t.view,landingHeader)) {
                    if(t.view.getId()==SEARCH_DUMMY)return t;
                    if(best==null || t.bounds.width()>best.bounds.width())best=t;
                }
                return best;
            }
            return firstInZone(Zone.SEARCH_HEADER,null,null);
        }

        private void select(Zone dest,Target selected) {
            if(selected==null)return;
            if(zone==Zone.CONTENT && current!=null)mainReturn.put(section,current);
            remembered.put(zone,current);
            zone=dest;current=selected;draw();
        }

        private void returnFromTop() {
            boolean bubble=isTopBubble(current);
            if ("SEARCH".equals(section) && !bubble && (genreList!=null || expandedHeader!=null)
                    && (labelIs(current,tabLabelId("SEARCH")) || (activeTabTarget()!=null && current.sameControl(activeTabTarget())))) {
                switchZone(Zone.SEARCH_HEADER);return;
            }
            Zone desired=bubble?Zone.CONTENT:upperReturnZone.get(section);
            if(desired==null || desired==Zone.TOP || desired==Zone.PLAYER)desired=Zone.CONTENT;
            Target exact=findRemembered(desired,bubble?mainReturn.get(section):upperReturn.get(section));
            if(exact!=null){select(desired,exact);return;}
            if(desired==Zone.CONTENT) {
                exact=findRemembered(Zone.CONTENT,mainReturn.get(section));
                if(exact!=null){select(Zone.CONTENT,exact);return;}
            }
            if("SEARCH".equals(section) && (genreList!=null || expandedHeader!=null))switchZone(Zone.SEARCH_HEADER);
            else switchZone(Zone.CONTENT);
        }

        private void switchZone(Zone destination) {
            cancelGridMotion();
            if (!refresh(true) || destination == zone) return;
            Target selected;
            if(destination==Zone.TOP) {
                upperReturn.put(section,current);
                upperReturnZone.put(section,zone);
                selected=activeTabTarget();
                if(selected==null)selected=firstInZone(destination,null,null);
            } else if(destination==Zone.SEARCH_HEADER) {
                selected=searchHeaderTarget();
            } else if(destination==Zone.CONTENT) {
                selected=findRemembered(Zone.CONTENT,mainReturn.get(section));
                if(selected==null) selected=findRemembered(destination,remembered.get(destination));
                if(selected==null) {
                    if(recentList!=null)selected=recentTarget(1);
                    if(selected==null)selected=firstInZone(destination,null,null);
                }
            } else selected=firstInZone(destination,remembered.get(destination),current);
            select(destination,selected);
            // Do not realign a tile when returning to an already selected
            // content element. Its scroll position must remain unchanged.
        }

        private boolean refresh(boolean allowDefault) {
            decor.getLocationOnScreen(location);
            screen.set(location[0], location[1], location[0] + decor.getWidth(), location[1] + decor.getHeight());
            String newSection = activeSection();
            if (!newSection.isEmpty()) section=newSection;
            targets.clear();
            scrollers.clear();
            gridTiles.clear();
            recentRows.clear();
            libraryCategories.clear();
            gridRoot = expandedHeader == null ? findGridRoot() : null;
            collect(decor, true);
            classifyZones();
            if(libraryGrid && gridRoot!=null){
                if(libraryMemoryRoot!=gridRoot){libraryMemoryRoot=gridRoot;libraryFirstRow.clear();libraryLastCategory=null;}
                if(!libraryCategories.isEmpty() && !gridTiles.isEmpty()){
                    Target first=null,last=null;
                    for(Target t:gridTiles)if(first==null || t.rawBounds.top<first.rawBounds.top)first=t;
                    for(Target t:libraryCategories)if(t.rawBounds.top<first.rawBounds.top
                            && (last==null || t.rawBounds.top>last.rawBounds.top))last=t;
                    if(last!=null){
                        libraryLastCategory=last;
                        libraryFirstRow.clear();
                        for(Target t:gridTiles)if(Math.abs(t.rawBounds.top-first.rawBounds.top)<=dp(10))libraryFirstRow.add(t);
                    }
                }
            }
            Target retained = null;
            if (current != null) {
                for (Target item : targets) {
                    if (item.zone == zone && item.sameControl(current)) {
                        retained = item;
                        break;
                    }
                }
            }
            if (recentMotion != null && zone == Zone.CONTENT) {
                Target destination = recentTarget(recentMotion.position);
                if (destination != null) retained = destination;
            }
            if (retained == null && gridMotion != null && zone == Zone.CONTENT && current != null)
                retained = liveTile(current);
            if (categoryJump && zone==Zone.CONTENT && jumpingCategory!=null) {
                for(Target t:libraryCategories)if(t.sameControl(jumpingCategory)){retained=t;break;}
            }
            if (retained==null && allowDefault && zone==Zone.TOP)retained=activeTabTarget();
            if (retained == null && allowDefault) retained = firstInZone(zone, current, null);
            if (retained == null && allowDefault && zone != Zone.CONTENT) {
                zone = Zone.CONTENT;
                retained = firstInZone(zone, remembered.get(zone), null);
            }
            if (retained == null && allowDefault && !targets.isEmpty()) {
                retained = targets.get(0);
                zone = retained.zone;
            }
            current = retained;
            draw();
            return current != null;
        }

        private void classifyZones() {
            // The mini-player controls are compact and share a baseline near the bottom.
            // Find that row before considering a partially visible album card or title row.
            Target row = null;
            int votes = 0;
            final float tolerance = Math.max(12f, screen.height() * .025f);
            for (Target anchor : targets) {
                if (!compactPlayerCandidate(screen, anchor.bounds)) continue;
                int count = 0;
                for (Target item : targets) {
                    if (compactPlayerCandidate(screen, item.bounds)
                            && Math.abs(item.bounds.centerY() - anchor.bounds.centerY()) <= tolerance) {
                        count++;
                    }
                }
                if (count > votes) {
                    votes = count;
                    row = anchor;
                }
            }
            final Integer playerBaseline = votes >= 2 ? row.bounds.centerY() : null;
            Rect nav = visibleBounds(topNav), bottom = visibleBounds(player);
            artworkViewport.set(screen);
            if (nav != null) artworkViewport.top = Math.max(screen.top, nav.bottom);
            if (bottom != null && bottom.top > screen.centerY())
                artworkViewport.bottom = Math.min(screen.bottom, bottom.top);
            else if (playerBaseline != null)
                artworkViewport.bottom = Math.min(screen.bottom,
                        playerBaseline - Math.round(screen.height() * .06f));
            if (artworkViewport.height() <= 0) artworkViewport.set(screen);
            contentBounds.set(screen);
            if (nav != null) contentBounds.top = Math.max(screen.top, nav.bottom + dp(2));
            if (bottom != null && bottom.top > screen.centerY())
                contentBounds.bottom = Math.min(screen.bottom, bottom.top - dp(2));
            else if (playerBaseline != null) contentBounds.bottom = Math.min(screen.bottom,
                    playerBaseline - Math.round(screen.height() * .06f));
            Rect headerBounds = visibleBounds(expandedHeader);
            if (headerBounds != null) contentBounds.top = Math.max(contentBounds.top, headerBounds.bottom + dp(2));
            java.util.Iterator<Target> iterator = targets.iterator();
            while (iterator.hasNext()) {
                Target item = iterator.next();
                if (inside(item.view, expandedHeader) || (genreList != null && inside(item.view,landingHeader)))
                    item.zone = Zone.SEARCH_HEADER;
                else if (isTopBubble(item) || inside(item.view, topNav) || (inside(item.view, appBar)
                        && item.bounds.centerY() < (nav != null ? nav.bottom + dp(12) : screen.top + screen.height() * .135f)))
                    item.zone = Zone.TOP;
                else if (bottom != null && inside(item.view, player)
                        && item.bounds.centerY() >= bottom.top) item.zone = Zone.PLAYER;
                else if (inside(item.view, tabHost) || inside(item.view, landingHeader)) item.zone = Zone.CONTENT;
                else item.zone = zoneFor(screen, item.bounds, playerBaseline);
                // Tiles beneath the floating mini-player may be partly exposed.
                // Retain their real geometry for the grid selection even if they're
                // not directly focusable within the bounded content area yet.
                if (isGridTile(item)) gridTiles.add(item);
                if (libraryGrid && gridRoot != null && inside(item.view,gridRoot)
                        && item.zone==Zone.CONTENT && !isGridTile(item)
                        && item.rawBounds.width()>=screen.width()*.55f
                        && item.rawBounds.height()<screen.height()*.18f)
                    libraryCategories.add(item);
                if (isRecentRow(item)) recentRows.add(item);
                if (inside(item.view, genreList) && genreClipTop > 0) {
                    Rect genreBounds = new Rect(contentBounds);
                    genreBounds.top = Math.max(genreBounds.top, genreClipTop);
                    if (!item.bounds.intersect(genreBounds)) { iterator.remove(); continue; }
                }
                // Clip the input/focus region, not the app's global layout.
                if (item.zone == Zone.CONTENT && !item.bounds.intersect(contentBounds)) iterator.remove();
                else if (item.zone == Zone.CONTENT && item.bounds.height() < dp(12)) iterator.remove();
            }
        }

        private static boolean compactPlayerCandidate(Rect screen, Rect bounds) {
            return bounds.centerY() >= screen.top + screen.height() * .84f
                    && bounds.centerX() > screen.left + screen.width() * .10f
                    && bounds.centerX() < screen.right - screen.width() * .10f
                    && bounds.width() < screen.width() * .105f
                    && bounds.height() < screen.height() * .15f;
        }

        private static Zone zoneFor(Rect screen, Rect bounds, Integer playerBaseline) {
            if (bounds.centerY() <= screen.top + screen.height() * .135f
                    && bounds.height() < screen.height() * .16f) return Zone.TOP;
            if (playerBaseline != null
                    && bounds.height() < screen.height() * .16f
                    && Math.abs(bounds.centerY() - playerBaseline) <= Math.max(12f, screen.height() * .04f)
                    && bounds.centerX() >= screen.left + screen.width() * .09f
                    && bounds.centerX() <= screen.right - screen.width() * .09f) {
                return Zone.PLAYER;
            }
            return Zone.CONTENT;
        }

        private Target firstInZone(Zone destination, Target previous, Target origin) {
            Target best = null;
            double bestScore = Double.POSITIVE_INFINITY;
            for (Target item : targets) {
                if (item.zone != destination) continue;
                if (previous != null && item.sameControl(previous)) return item;
                double score;
                if (origin != null && destination != Zone.CONTENT) {
                    score = Math.abs(item.bounds.centerX() - origin.bounds.centerX())
                            + .25 * Math.abs(item.bounds.centerY() - origin.bounds.centerY());
                } else if (previous != null) {
                    score = Math.abs(item.bounds.centerX() - previous.bounds.centerX())
                            + Math.abs(item.bounds.centerY() - previous.bounds.centerY());
                } else {
                    score = item.bounds.top - screen.top + .15 * (item.bounds.left - screen.left);
                }
                if (score < bestScore) {
                    bestScore = score;
                    best = item;
                }
            }
            return best;
        }

        private void collect(View view, boolean root) {
            if (!view.isShown() || view.getAlpha() <= .02f) return;
            Rect bounds = new Rect();
            if (!view.getLocalVisibleRect(bounds)) return;
            view.getLocationOnScreen(location);
            bounds.offset(location[0], location[1]);
            if (!bounds.intersect(screen)) return;

            if (ComposeNodes.isHost(view)) {
                ComposeNodes.collect(view, screen, targets, scrollers, gridRoot != null && inside(view, gridRoot));
            } else {
                boolean scrollable = view.canScrollVertically(1) || view.canScrollVertically(-1)
                        || view.canScrollHorizontally(1) || view.canScrollHorizontally(-1);
                if (!root && scrollable) scrollers.add(new Target(view, null, 0, bounds, null));
                if (!root && (!scrollable || view == edit) && view.isEnabled() && (view.isClickable() || view == edit)
                        && bounds.height() < screen.height() * .83f) {
                    Target item = new Target(view, null, 0, bounds, null);
                    view.getLocationOnScreen(location);
                    item.rawBounds.set(location[0], location[1],
                            location[0] + view.getWidth(), location[1] + view.getHeight());
                    addTarget(targets, item);
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), false);
            }
        }

        private Target inDirection(Rect origin, int direction) {
            Target nearest = null;
            double min = Double.POSITIVE_INFINITY;
            for (Target candidate : targets) {
                if (candidate == current || candidate.zone != zone) continue;
                double score = distance(origin, candidate.bounds, direction);
                if (score < min) {
                    min = score;
                    nearest = candidate;
                }
            }
            return nearest;
        }

        private static double distance(Rect from, Rect to, int direction) {
            boolean horizontal = direction == KeyEvent.KEYCODE_DPAD_LEFT || direction == KeyEvent.KEYCODE_DPAD_RIGHT;
            boolean forward = direction == KeyEvent.KEYCODE_DPAD_RIGHT || direction == KeyEvent.KEYCODE_DPAD_DOWN;
            int centerDelta = horizontal ? to.centerX() - from.centerX() : to.centerY() - from.centerY();
            if (forward ? centerDelta <= 1 : centerDelta >= -1) return Double.POSITIVE_INFINITY;
            int cross = horizontal ? Math.abs(to.centerY() - from.centerY()) : Math.abs(to.centerX() - from.centerX());
            int separation = horizontal
                    ? Math.max(to.top - from.bottom, from.top - to.bottom)
                    : Math.max(to.left - from.right, from.left - to.right);
            int main = horizontal
                    ? (forward ? to.left - from.right : from.left - to.right)
                    : (forward ? to.top - from.bottom : from.top - to.bottom);
            return Math.max(main, 0) + .17 * Math.abs(centerDelta) + .28 * cross + 2.8 * Math.max(separation, 0);
        }

        private boolean scroll(int direction) {
            if (zone != Zone.CONTENT || current == null
                    || SystemClock.uptimeMillis() - lastScroll < SCROLL_COOLDOWN_MS) return false;
            final Rect anchor = new Rect(current.bounds);
            int pageAction;
            switch (direction) {
                case KeyEvent.KEYCODE_DPAD_UP: pageAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId(); break;
                case KeyEvent.KEYCODE_DPAD_DOWN: pageAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId(); break;
                case KeyEvent.KEYCODE_DPAD_LEFT: pageAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.getId(); break;
                default: pageAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId();
            }
            boolean forward = direction == KeyEvent.KEYCODE_DPAD_DOWN || direction == KeyEvent.KEYCODE_DPAD_RIGHT;
            int genericAction = forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
            List<Target> candidates = new ArrayList<>(scrollers);
            candidates.sort((a, b) -> Long.compare(a.area(), b.area()));
            for (Target item : candidates) {
                if (!item.bounds.contains(anchor.centerX(), anchor.centerY())) continue;
                if (item.scroll(pageAction, genericAction, direction)) {
                    lastScroll = SystemClock.uptimeMillis();
                    decor.postDelayed(() -> {
                        if (!active || zone != Zone.CONTENT) return;
                        refresh(true);
                        Target next = inDirection(anchor, direction);
                        if (next != null) {
                            current = next;
                            draw();
                        }
                    }, 180L);
                    return true;
                }
            }
            return false;
        }

        private void scheduleRefresh() {
            decor.removeCallbacks(refreshAfterAction);
            decor.postDelayed(refreshAfterAction, 180L);
        }

        private void draw() {
            if (!active || current == null) {
                if (ring.getCallback() != null) decor.getOverlay().remove(ring);
                return;
            }
            // Keep the actual ring geometry, then clip the drawing itself. This
            // avoids an artificial edge when the card passes under a fixed bar.
            Rect local = new Rect(isGridTile(current) || isRecentRow(current) ? current.rawBounds : current.bounds);
            Rect clip = zone == Zone.CONTENT ? new Rect(contentBounds) : new Rect(screen);
            if (zone == Zone.CONTENT && inside(current.view,genreList) && genreClipTop > 0)
                clip.top = Math.max(clip.top,genreClipTop);
            if (!Rect.intersects(local, clip)) {
                if (ring.getCallback() != null) decor.getOverlay().remove(ring);
                return;
            }
            local.offset(-screen.left, -screen.top);
            clip.offset(-screen.left, -screen.top);
            ring.setClip(clip);
            ring.setBounds(local);
            if (ring.getCallback() == null) decor.getOverlay().add(ring);
            ring.invalidateSelf();
        }

        void hide() {
            cancelGridMotion();
            cancelVertical();
            active = false;
            if (current != null) remembered.put(zone, current);
            current = null;
            draw();
        }
    }

    private static void addTarget(List<Target> targets, Target value) {
        if (value.bounds.width() < 12 || value.bounds.height() < 12) return;
        for (Target target : targets) {
            if (target.bounds.equals(value.bounds)) {
                if (value.view instanceof EditText && !(target.view instanceof EditText)) {
                    targets.set(targets.indexOf(target), value);
                }
                return;
            }
        }
        targets.add(value);
    }

    private static final class Target {
        final View view;
        final AccessibilityNodeProvider provider;
        final int id;
        final Rect bounds;
        final Rect rawBounds;
        final List<AccessibilityNodeInfo.AccessibilityAction> actions;
        Zone zone = Zone.CONTENT;
        CharSequence label;
        boolean selected;

        Target(View view, AccessibilityNodeProvider provider, int id, Rect bounds,
               List<AccessibilityNodeInfo.AccessibilityAction> actions) {
            this.view = view;
            this.provider = provider;
            this.id = id;
            this.bounds = bounds;
            this.rawBounds = new Rect(bounds);
            this.actions = actions == null ? null : new ArrayList<>(actions);
            this.label = view.getContentDescription();
            if(this.label==null && view instanceof android.widget.TextView)
                this.label=((android.widget.TextView)view).getText();
            this.selected=view.isSelected();
        }

        long area() { return (long) bounds.width() * bounds.height(); }

        boolean sameControl(Target target) { return view == target.view && id == target.id; }

        boolean has(int action) {
            if (actions == null) return action == AccessibilityNodeInfo.ACTION_CLICK ? view.isClickable() : view.isLongClickable();
            for (AccessibilityNodeInfo.AccessibilityAction value : actions) {
                if (value.getId() == action) return true;
            }
            return false;
        }

        boolean activate(int action) {
            if (provider != null) return provider.performAction(id, action, null);
            if (action == AccessibilityNodeInfo.ACTION_CLICK) return view.performClick();
            if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) return view.performLongClick();
            return view.performAccessibilityAction(action, null);
        }

        Rect liveBounds() {
            if (provider == null) return visibleBounds(view);
            AccessibilityNodeInfo node = provider.createAccessibilityNodeInfo(id);
            if (node == null) return null;
            try {
                if (!node.isVisibleToUser()) return null;
                Rect rect = new Rect();
                node.getBoundsInScreen(rect);
                return rect;
            } finally { node.recycle(); }
        }

        Rect liveRawBounds() {
            if (provider != null) {
                Rect full = ComposeNodes.fullBounds(view, id);
                return full != null ? full : liveBounds();
            }
            int[] xy = new int[2];
            view.getLocationOnScreen(xy);
            return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
        }

        boolean canScrollVertically() {
            if (provider != null) return ComposeNodes.hasVerticalScroll(view, id);
            return view.canScrollVertically(1) || view.canScrollVertically(-1);
        }

        boolean scrollPixels(int delta) {
            if (delta == 0) return true;
            if (provider != null) return ComposeNodes.scrollVerticalBy(view, id, delta);
            if (!view.canScrollVertically(delta > 0 ? 1 : -1)) return false;
            view.scrollBy(0, delta);
            return true;
        }

        boolean scroll(int pageAction, int genericAction, int direction) {
            if (provider != null) {
                return (has(pageAction) && activate(pageAction))
                        || (has(genericAction) && activate(genericAction));
            }
            int sign = direction == KeyEvent.KEYCODE_DPAD_DOWN || direction == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            boolean vertical = direction == KeyEvent.KEYCODE_DPAD_UP || direction == KeyEvent.KEYCODE_DPAD_DOWN;
            boolean canScroll = vertical ? view.canScrollVertically(sign) : view.canScrollHorizontally(sign);
            if (!canScroll) return false;
            if (activate(pageAction) || activate(genericAction)) return true;
            if (vertical) {
                view.scrollBy(0, sign * Math.max(1, view.getHeight() / 2));
                return true;
            }
            return false;
        }
    }

    static final class TopGeometry {
        static int tabIndex(String name) {
            switch(name) {
                case "HOME":return 1;case "NEW":return 2;case "RADIO":return 3;
                case "LIBRARY":return 4;case "SEARCH":return 5;default:return -1;
            }
        }
        static int[] bubbleLefts(int navRight,int screenRight,int gap,int[] widths) {
            int total=0;for(int w:widths)total+=w;
            // Keep equal gaps even at narrow widths; never move a bubble over
            // the central navigation bar.
            int effective=widths.length==0?gap:Math.max(0,Math.min(gap,(screenRight-navRight-total)/widths.length));
            int[] result=new int[widths.length];int x=navRight+effective;
            for(int i=0;i<widths.length;i++){result[i]=x;x+=widths[i]+effective;}
            return result;
        }
    }

    static final class RecentGeometry {
        // Position 0 is the non-media history header. First three rows keep
        // their original positions. The last row keeps the fourth slot.
        static int targetTop(int position,int count,int[] home,int anchor,int precedingHeight) {
            if (position < 1 || position >= count) return Integer.MIN_VALUE;
            if (position <= 3) return home[position];
            if (anchor == Integer.MIN_VALUE) return Integer.MIN_VALUE;
            return position == count-1 ? anchor+precedingHeight : anchor;
        }

        static int fitEnd(int desired, int position, int count, int height, int nextHeight, int end) {
            if (position == count-1) return Math.min(desired,end-height);
            if (position == count-2 && position>=3) return Math.min(desired,end-height-nextHeight);
            return desired;
        }
    }

    static final class GridGeometry {
        static boolean isTile(Rect screen, Rect bounds) {
            return bounds.width() >= screen.width() * .115f
                    && bounds.width() <= screen.width() * .42f
                    && bounds.height() >= bounds.width() * .27f
                    && bounds.height() <= bounds.width() * 1.65f;
        }

        static int rowDistance(Rect origin, Rect candidate, boolean forward, int tolerance) {
            int delta = forward ? candidate.top - origin.top : origin.top - candidate.top;
            return delta > tolerance ? delta : -1;
        }

        static int nextRow(Rect origin, List<Rect> candidates, boolean forward, int tolerance) {
            int nearest = Integer.MAX_VALUE;
            for (Rect candidate : candidates) {
                int delta = rowDistance(origin, candidate, forward, tolerance);
                if (delta >= 0 && delta < nearest) nearest = delta;
            }
            if (nearest == Integer.MAX_VALUE) return -1;
            int selected = -1;
            int crossDistance = Integer.MAX_VALUE;
            for (int i = 0; i < candidates.size(); i++) {
                Rect candidate = candidates.get(i);
                int delta = rowDistance(origin, candidate, forward, tolerance);
                if (delta < 0 || delta > nearest + tolerance) continue;
                int cross = Math.abs(candidate.centerX() - origin.centerX());
                if (cross < crossDistance) {
                    crossDistance = cross;
                    selected = i;
                }
            }
            return selected;
        }

        static Rect artworkFallback(Rect tile, boolean library) {
            Rect image = new Rect(tile);
            // Genre artwork fills a landscape card. Library albums have square
            // artwork at the top with one or more text rows below.
            if (library) image.bottom = image.top + Math.min(image.width(), image.height());
            return image;
        }

        static boolean artworkChild(Rect tile, Rect candidate) {
            int tolerance = Math.max(3, Math.round(tile.width() * .035f));
            return candidate.width() >= tile.width() * .70f
                    && candidate.width() <= tile.width() + tolerance
                    && Math.abs(candidate.width() - candidate.height()) <= tolerance
                    && candidate.left >= tile.left - tolerance
                    && candidate.right <= tile.right + tolerance
                    && candidate.top >= tile.top - tolerance
                    && candidate.top <= tile.top + Math.max(tolerance, tile.height() / 7)
                    && candidate.bottom <= tile.bottom + tolerance;
        }

        static int alignmentDelta(Rect viewport, Rect artwork) {
            return artwork.centerY() - viewport.centerY();
        }
    }

    private static final class ComposeNodes {
        private static final String HOST = "androidx.compose.ui.platform.a";
        private static Field delegate;
        private static Field mapKeys;
        private static Method visibleNodes;
        private static Method containsId;
        private static boolean incompatible;

        private static Method mapGet, semanticLookup, scrollInvoke;
        private static Field nodeField, configField, scrollByKey, verticalKey, actionField;

        private static Object semanticValue(View view, int id, boolean scroll) throws ReflectiveOperationException {
            if (delegate == null || visibleNodes == null) return null;
            Object map = visibleNodes.invoke(delegate.get(view));
            if (map == null) return null;
            if (scrollInvoke == null) {
                mapGet = visibleNodes.getReturnType().getMethod("b", int.class);
                ClassLoader loader = view.getClass().getClassLoader();
                Class<?> config = Class.forName("w1.q", false, loader);
                Class<?> key = Class.forName("w1.K", false, loader);
                nodeField = Class.forName("w1.A", false, loader).getField("a");
                configField = Class.forName("w1.y", false, loader).getField("d");
                scrollByKey = Class.forName("w1.p", false, loader).getField("d");
                verticalKey = Class.forName("w1.D", false, loader).getField("v");
                semanticLookup = Class.forName("w1.r", false, loader).getMethod("a", config, key);
                actionField = Class.forName("w1.a", false, loader).getField("b");
                scrollInvoke = Class.forName("pi.p", false, loader).getMethod("invoke", Object.class, Object.class);
            }
            Object entry = mapGet.invoke(map, id);
            if (entry == null) return null;
            Object config = configField.get(nodeField.get(entry));
            return semanticLookup.invoke(null, config, (scroll ? scrollByKey : verticalKey).get(null));
        }

        static boolean hasVerticalScroll(View view, int id) {
            try {
                return semanticValue(view, id, false) != null && semanticValue(view, id, true) != null;
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return false;
            }
        }

        static boolean scrollVerticalBy(View view, int id, int pixels) {
            try {
                if (semanticValue(view, id, false) == null) return false;
                Object action = semanticValue(view, id, true);
                if (action == null) return false;
                Object callback = actionField.get(action);
                if (callback == null) return false;
                // Same callback the app's accessibility provider calls, but with
                // the measured pixel distance instead of its viewport-sized default.
                return Boolean.TRUE.equals(scrollInvoke.invoke(callback, 0f, (float) pixels));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                android.util.Log.d("AppleMusicTvFocus", "Precise Compose scroll unavailable", ex);
                return false;
            }
        }

        static boolean canScrollDirection(View view,int id,int direction) {
            try {
                Object range=semanticValue(view,id,false);
                if(range==null)return false;
                Class<?> rangeType=Class.forName("w1.n");
                Class<?> callback=Class.forName("pi.a");
                Method invoke=callback.getMethod("invoke");
                float value=((Number)invoke.invoke(rangeType.getField("a").get(range))).floatValue();
                float max=((Number)invoke.invoke(rangeType.getField("b").get(range))).floatValue();
                return direction<0?value>0:value<max;
            } catch(ReflectiveOperationException|RuntimeException e){return true;}
        }

        static boolean scrollToStart(View view,int id){
            try {
                if(semanticValue(view,id,false)==null)return false;
                Object map=visibleNodes.invoke(delegate.get(view));
                Object entry=mapGet.invoke(map,id);
                if(entry==null)return false;
                Object config=configField.get(nodeField.get(entry));
                Object key=Class.forName("w1.p").getField("f").get(null);
                Object action=semanticLookup.invoke(null,config,key);
                if(action!=null) {
                    Object cb=actionField.get(action);
                    if(cb!=null) return Boolean.TRUE.equals(Class.forName("pi.l").getMethod("invoke",Object.class).invoke(cb,0));
                }
                return scrollVerticalBy(view,id,-100000);
            } catch(ReflectiveOperationException|RuntimeException e){return false;}
        }

        private static final java.util.WeakHashMap<Object,BubbleOffset> bubbleOffsets=new java.util.WeakHashMap<>();
        private static final class BubbleOffset {
            final Object original, combined;
            final float x,y;
            final Rect expected;
            BubbleOffset(Object original,Object combined,float x,float y,Rect expected){
                this.original=original;this.combined=combined;this.x=x;this.y=y;this.expected=expected;
            }
        }

        static boolean relocateBubble(View view,int id,Rect bounds,int dx,int dy) {
            try {
                Object semantic=geometryNode(view,visibleNodes.invoke(delegate.get(view)),id);
                if(semantic==null)return false;
                Object layout=layoutField.get(semantic);
                Class<?> layoutClass=Class.forName("o1.C");
                Method parent=layoutClass.getMethod("H");
                // Move the compact outer bubble node, not the surrounding
                // full-screen content host or the layout of the toolbar.
                for(int i=0;i<4;i++){
                    Object up=parent.invoke(layout);
                    if(up==null)break;
                    Rect r=coordinatesBounds(view,outerCoordinator.get(nodeCoordinator.get(up)));
                    int tolerance=Math.round(view.getResources().getDisplayMetrics().density*8);
                    if(r==null || r.width()>bounds.width()+tolerance || r.height()>bounds.height()+tolerance
                            || !r.contains(bounds))break;
                    layout=up;
                }
                Field modifier=layoutClass.getField("n0");
                Object base=modifier.get(layout);
                BubbleOffset previous=bubbleOffsets.get(layout);
                float density=view.getResources().getDisplayMetrics().density;
                float x=dx/density,y=dy/density;
                if(previous!=null && base==previous.combined) {
                    base=previous.original;
                    x+=previous.x;y+=previous.y;
                    // Ignore stale accessibility coordinates while layout is
                    // still applying the previous modifier.
                    if(view.isLayoutRequested() || Math.abs(bounds.left-previous.expected.left)>4 || Math.abs(bounds.top-previous.expected.top)>4)return false;
                }
                // Bounded absolute offset: when semantics fail to follow the
                // moved node, do not accumulate unbounded translations.
                if(Math.abs(x)>view.getWidth()/density || Math.abs(y)>view.getHeight()/density)return false;
                Class<?> mod=Class.forName("O0.i");
                java.lang.reflect.Constructor<?> offset=Class.forName("S.t0")
                        .getDeclaredConstructor(float.class,float.class,Class.forName("S.v0"));
                offset.setAccessible(true);
                Object prefix=offset.newInstance(x,y,null);
                java.lang.reflect.Constructor<?> combine=Class.forName("O0.f").getDeclaredConstructor(mod,mod);
                combine.setAccessible(true);
                Object combined=combine.newInstance(prefix,base);
                layoutClass.getMethod("j",mod).invoke(layout,combined);
                Rect expected=new Rect(bounds);expected.offset(dx,dy);
                bubbleOffsets.put(layout,new BubbleOffset(base,combined,x,y,expected));
                return true;
            } catch(ReflectiveOperationException|RuntimeException e){
                android.util.Log.d("AppleMusicTvFocus","Bubble relocation unavailable",e);return false;
            }
        }

        private static Method geometryMapGet, coordinatesOfNode, rootCoordinates, unclipBounds, transformToScreen, layoutChildren;
        private static Field geometryNode, layoutField, nodeCoordinator, outerCoordinator;
        private static Field rectLeft, rectTop, rectRight, rectBottom;

        private static Object geometryNode(View host, Object map, int id) throws ReflectiveOperationException {
            if (map == null) return null;
            if (transformToScreen == null) {
                ClassLoader loader = host.getClass().getClassLoader();
                Class<?> coord = Class.forName("m1.A", false, loader);
                Class<?> semantic = Class.forName("w1.y", false, loader);
                geometryMapGet = visibleNodes.getReturnType().getMethod("b", int.class);
                geometryNode = Class.forName("w1.A", false, loader).getField("a");
                coordinatesOfNode = semantic.getMethod("d");
                rootCoordinates = Class.forName("F.c", false, loader).getMethod("j", coord);
                unclipBounds = coord.getMethod("K", coord, boolean.class);
                Class<?> rect = Class.forName("U0.d", false, loader);
                rectLeft = rect.getField("a");
                rectTop = rect.getField("b");
                rectRight = rect.getField("c");
                rectBottom = rect.getField("d");
                Class<?> layout = Class.forName("o1.C", false, loader);
                layoutField = semantic.getField("c");
                layoutChildren = layout.getMethod("A");
                nodeCoordinator = layout.getField("i0");
                outerCoordinator = Class.forName("o1.Z", false, loader).getField("d");
                transformToScreen = delegate.getType().getMethod("M", float.class, float.class, float.class, float.class);
            }
            Object entry = geometryMapGet.invoke(map, id);
            return entry == null ? null : geometryNode.get(entry);
        }

        private static Rect coordinatesBounds(View host, Object coord) throws ReflectiveOperationException {
            if (coord == null) return null;
            Object root = rootCoordinates.invoke(null, coord);
            Object rect = unclipBounds.invoke(root, coord, false);
            if (rect == null) return null;
            Rect actual = (Rect) transformToScreen.invoke(delegate.get(host),
                    rectLeft.getFloat(rect), rectTop.getFloat(rect), rectRight.getFloat(rect), rectBottom.getFloat(rect));
            return actual != null && actual.width() > 0 && actual.height() > 0 ? actual : null;
        }

        private static Rect fullBounds(View host, Object map, int id) throws ReflectiveOperationException {
            Object node = geometryNode(host, map, id);
            return node == null ? null : coordinatesBounds(host, coordinatesOfNode.invoke(node));
        }

        static Rect fullBounds(View host, int id) {
            try {
                if (delegate == null || visibleNodes == null) return null;
                return fullBounds(host, visibleNodes.invoke(delegate.get(host)), id);
            } catch (ReflectiveOperationException | RuntimeException ex) { return null; }
        }

        // Find the actual measured square artwork container in the unmerged
        // Compose layout tree. This also works when album title and art are
        // represented by a single accessibility click target.
        static Rect artworkBounds(View host, int id, Rect tile) {
            try {
                Object node = geometryNode(host, visibleNodes.invoke(delegate.get(host)), id);
                if (node == null) return null;
                Rect best = null;
                Object layout = layoutField.get(node);
                Object children = layoutChildren.invoke(layout);
                if (!(children instanceof List)) return null;
                int[] budget = {48};
                for (Object child : (List<?>) children) {
                    best = bestArtwork(host, child, tile, best, 0, budget);
                }
                return best;
            } catch (ReflectiveOperationException | RuntimeException ex) { return null; }
        }

        private static Rect bestArtwork(View host, Object layout, Rect tile, Rect best,
                                        int depth, int[] budget) throws ReflectiveOperationException {
            if (layout == null || depth > 5 || budget[0]-- <= 0) return best;
            Rect actual = coordinatesBounds(host, outerCoordinator.get(nodeCoordinator.get(layout)));
            if (actual != null && GridGeometry.artworkChild(tile, actual)
                    && (best == null || actual.width() > best.width()
                    || (actual.width() == best.width() && actual.top < best.top))) best = actual;
            Object children = layoutChildren.invoke(layout);
            if (children instanceof List) {
                for (Object child : (List<?>) children)
                    best = bestArtwork(host, child, tile, best, depth + 1, budget);
            }
            return best;
        }

        static boolean isHost(View view) { return HOST.equals(view.getClass().getName()); }

        static void collect(View view, Rect screen, List<Target> targets, List<Target> scrollers, boolean grid) {
            if (incompatible) return;
            AccessibilityNodeProvider provider = view.getAccessibilityNodeProvider();
            if (provider == null) return;
            try {
                if (delegate == null) {
                    delegate = view.getClass().getDeclaredField("d0");
                    delegate.setAccessible(true);
                    visibleNodes = delegate.getType().getDeclaredMethod("s");
                    visibleNodes.setAccessible(true);
                    Class<?> mapType = visibleNodes.getReturnType();
                    mapKeys = mapType.getDeclaredField("b");
                    mapKeys.setAccessible(true);
                    containsId = mapType.getDeclaredMethod("a", int.class);
                    containsId.setAccessible(true);
                }
                Object map = visibleNodes.invoke(delegate.get(view));
                if (map == null) return;
                int[] keys = (int[]) mapKeys.get(map);
                HashSet<Integer> seen = new HashSet<>();
                for (int id : keys) {
                    if (!seen.add(id) || !Boolean.TRUE.equals(containsId.invoke(map, id))) continue;
                    AccessibilityNodeInfo node = provider.createAccessibilityNodeInfo(id);
                    if (node == null) continue;
                    try {
                        if (!node.isVisibleToUser() || !node.isEnabled()) continue;
                        Rect bounds = new Rect();
                        node.getBoundsInScreen(bounds);
                        if (!bounds.intersect(screen)) continue;
                        Target item = new Target(view, provider, id, bounds, node.getActionList());
                        item.label = node.getContentDescription() != null ? node.getContentDescription() : node.getText();
                        item.selected = node.isSelected();
                        if (node.isScrollable() || item.has(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                                || item.has(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                                || item.has(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId())
                                || item.has(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId())) {
                            scrollers.add(item);
                        }
                        if (id != -1 && item.has(AccessibilityNodeInfo.ACTION_CLICK)
                                && bounds.height() < screen.height() * .83f) {
                            if (grid && bounds.width() >= screen.width() * .115f) {
                                try {
                                    Rect complete = fullBounds(view, map, id);
                                    if (complete != null) item.rawBounds.set(complete);
                                } catch (ReflectiveOperationException | RuntimeException ignored) {}
                            }
                            addTarget(targets, item);
                        }
                    } finally {
                        node.recycle();
                    }
                }
            } catch (NoSuchFieldException | NoSuchMethodException error) {
                incompatible = true;
            } catch (ReflectiveOperationException | RuntimeException error) {
                // Compose can replace the semantics tree during a screen transition.
                android.util.Log.d("AppleMusicTvFocus", "Semantics snapshot could not be collected", error);
            }
        }
    }

    private static final class FocusRing extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float width;
        private final Rect clip = new Rect();

        void setClip(Rect bounds) { clip.set(bounds); }

        FocusRing(float density) { width = Math.max(4f, density * 3f); }

        @Override public void draw(Canvas canvas) {
            RectF frame = new RectF(getBounds());
            frame.inset(width, width);
            if (frame.isEmpty()) return;
            int saved = canvas.save();
            canvas.clipRect(clip);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width * 2f);
            paint.setColor(Color.BLACK);
            canvas.drawRoundRect(frame, width * 2, width * 2, paint);
            paint.setStrokeWidth(width);
            paint.setColor(0xff93e5ff);
            canvas.drawRoundRect(frame, width * 2, width * 2, paint);
            canvas.restoreToCount(saved);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}

