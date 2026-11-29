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
    enum DetailRole { ARTIST, DESCRIPTION, PLAY, SHUFFLE, DOWNLOAD, TRACK, CARD, LINK, UNKNOWN }
    private static final int DETAIL_ARTIST=0x7f0a0275, DETAIL_DESCRIPTION=0x7f0a0277,
            DETAIL_TRACK=0x7f0a027a, DETAIL_TITLE=0x7f0a0ad7,
            DETAIL_PLAY=0x7f0a01a8, DETAIL_PLAY_KNOCKOUT=0x7f0a01a9, DETAIL_PLAY_UBER=0x7f0a01ab,
            DETAIL_HEADER_PLAY=0x7f0a064a, DETAIL_PLAYBACK=0x7f0a08b7,
            DETAIL_PLAY_LABEL=0x7f1407d1, DETAIL_FULL_ALBUM=0x7f1409e2;

    // IDs from the pinned 7.0.0 build, not coordinates or translated labels.
    private static final int TOP_NAV = 0x7f0a0b08, TAB_HOST = 0x7f0a0a9d,
            APP_BAR = 0x7f0a03f4, LANDING_SEARCH = 0x7f0a03f5,
            SEARCH_BAR = 0x7f0a0972, SEARCH_EDIT = 0x7f0a098a,
            SEARCH_VIEW = 0x7f0a0998, SEARCH_BODY = 0x7f0a03fe,
            SEARCH_DUMMY = 0x7f0a032b, MINI_PLAYER = 0x7f0a078c,
            MINI_PLAYER_CONTENT = 0x7f0a0790, MORE_OPTIONS = 0x7f1406fa,
            LANDING_LIST = 0x7f0a06b6, LANDING_ARTWORK = 0x7f0a097c,
            RECENT_LIST = 0x7f0a0987, RECENT_CLEAR = 0x7f0a0652,
            NEW_PLAYLIST = 0x7f140784, LIBRARY_SEARCH = 0x7f0a06cb, ARTIST_LIBRARY_SEARCH = 0x7f0a010b;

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
        private View topNav, player, tabHost, appBar, expandedHeader, landingHeader, localSearchHeader;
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
        private Rect measuredTopNav;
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
        private View detailRoot, openingRoot, navigationRoot, detailBackRoot;
        private Object detailFragment;
        private String albumArtist="",albumDescription="";
        private Target openingTile;
        private long detailDeadline;
        private boolean detailAwaiting, detailEntryPending;
        private long detailBackDeadline, lastDetailTransitionCheck;
        private final ArrayDeque<DetailReturn> detailHistory=new ArrayDeque<>();
        private DetailReturn openingReturn, pendingReturn;
        private String navigationScope="";
        private long returnDeadline;
        private static final class DetailReturn {
            final Target tile;
            final View root, grid;
            final String label, section;
            final int adapterPosition;
            final Target container;
            int attempts;
            DetailReturn(Target tile,View root,View grid,String label,String section,int adapterPosition,Target container){
                this.tile=tile;this.root=root;this.grid=grid;this.label=label;this.section=section;
                this.adapterPosition=adapterPosition;this.container=container;
            }
        }
        private int libraryTileGap;
        private final List<Target> detailTargets=new ArrayList<>(), detailText=new ArrayList<>();
        private final List<DetailBlock> detailBlocks=new ArrayList<>();
        private final java.util.Map<String,ShelfMemory> shelfMemory=new java.util.HashMap<>();
        private final java.util.Map<String,String> shelfAliases=new java.util.HashMap<>();
        private final java.util.Map<Target,Target> horizontalContainers=new java.util.IdentityHashMap<>(),
                verticalContainers=new java.util.IdentityHashMap<>();
        private final ArrayDeque<Integer> detailKeys=new ArrayDeque<>();
        private DetailMotion detailMotion;
        private ValueAnimator detailAnimator;

        private static final class ShelfMemory {
            int anchorOffset=Integer.MIN_VALUE;
            Target selected;
        }

        private static final class DetailBlock {
            final List<Target> items=new ArrayList<>();
            Target shelf;
            String key;
            int top() { int top=Integer.MAX_VALUE; for(Target t:items)top=Math.min(top,t.rawBounds.top);return top; }
            boolean carousel(){return items.get(0).detailRole==DetailRole.CARD;}
            boolean headerControls(){return DetailGeometry.isHeaderAction(items.get(0).detailRole);}
            int bottom(){int y=Integer.MIN_VALUE;for(Target t:items)y=Math.max(y,t.rawBounds.bottom);return y;}
        }

        private static final class DetailMotion {
            final int direction;
            final Target origin;
            Target destination, container;
            String shelfKey;
            int attempts, alignmentAttempts, oldAxis=Integer.MIN_VALUE, estimatedAxis, lastDeltaSign;
            Target seekAnchor;
            int seekAnchorAxis, requestedStep;
            DetailMotion(int direction,Target origin){this.direction=direction;this.origin=origin;}
            boolean horizontal(){return direction==KeyEvent.KEYCODE_DPAD_LEFT || direction==KeyEvent.KEYCODE_DPAD_RIGHT;}
            int sign(){return direction==KeyEvent.KEYCODE_DPAD_DOWN || direction==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1;}
        }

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
                cancelDetailMotion();
                if (pendingVerticalKey == KeyEvent.KEYCODE_DPAD_UP)
                    switchZone(TopGeometry.upDestination(zone,hasSearchHeader()));
                else switchZone(Zone.PLAYER);
            };
            decor.getViewTreeObserver().addOnPreDrawListener(() -> {
                layoutChanged = false;
                updateSearch();
                if(detailAwaiting || detailEntryPending || pendingReturn!=null || detailBackRoot!=null
                        || detailRoot!=null&&!detailRoot.isShown()) updateDetailState();
                if (!imeVisible() && !layoutChanged) updateTopActions();
                if (gridMotion != null || recentMotion != null || categoryJump || detailMotion != null) trackGridFocus();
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
            localSearchHeader = null;
            if (expandedHeader == null && visibleBounds(landingHeader) == null) {
                for (int id : new int[]{LIBRARY_SEARCH, ARTIST_LIBRARY_SEARCH}) {
                    View candidate = root.findViewById(id);
                    if (visibleBounds(candidate) != null) { localSearchHeader = candidate; break; }
                }
            }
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

        private List<Target> navTabs(List<Target> source) {
            List<Target> tabs=new ArrayList<>();
            Rect host=visibleBounds(topNav);
            if(host==null)return tabs;
            for (Target t:source) if(inside(t.view,topNav)
                    && t.bounds.width()<screen.width()*.34f
                    && t.bounds.height()<=host.height())tabs.add(t);
            tabs.sort((a,b)->Integer.compare(a.bounds.centerX(),b.bounds.centerX()));
            return tabs;
        }

        private Target activeTabTarget() {
            List<Target> tabs = navTabs(targets);
            Target fallback = null;
            for (Target t:tabs) {
                if (labelIs(t,tabLabelId(section))) return t;
                if (t.selected) fallback=t;
            }
            if (fallback != null) return fallback;
            int index = TopGeometry.tabIndex(section);
            if (index>=1 && tabs.size()>=6) return tabs.get(index);
            return tabs.isEmpty()?null:tabs.get(Math.max(0,Math.min(tabs.size()-1,index-1)));
        }

        private boolean isTopBubble(Target t) {
            if(t==null || inside(t.view,topNav) || !section.equals(topActionSection)) return false;
            for (Target b:topActions) if (t.sameControl(b)) return true;
            return false;
        }

        private void collectBubbleCandidates(View root,List<Target> candidates) {
            if (root==null || !root.isShown() || root.getAlpha()<=.02f) return;
            Rect visible=visibleBounds(root);
            // Only inspect hosts intersecting the upper part of the window.
            if(visible==null || visible.top>screen.top+screen.height()*.28f) return;
            if (ComposeNodes.isHost(root)) {
                ComposeNodes.collect(root,screen,candidates,new ArrayList<>(),false);
                return;
            }
            if(root.isClickable() && root.isEnabled()) addTarget(candidates,new Target(root,null,0,visible,null));
            if(root instanceof ViewGroup) {
                ViewGroup g=(ViewGroup)root;
                for(int i=0;i<g.getChildCount();i++)collectBubbleCandidates(g.getChildAt(i),candidates);
            }
        }

        private Rect actualTopNav(List<Target> source) {
            Rect host=visibleBounds(topNav);
            if(host==null)return null;
            // top_nav_tabs is match-constraint, not the visible pill. Take
            // the union of the actual tab hitboxes, or the native nav model's
            // onGloballyPositioned bounds (which include the pill padding).
            List<Target> tabs=navTabs(source);
            List<Rect> rects=new ArrayList<>();
            for(Target t:tabs) rects.add(t.bounds);
            Rect measured=TopGeometry.tabBounds(host,rects,dp(4));
            if(navModel!=null) {
                try {
                    Object coordinate=navModel.getClass().getMethod("getTopNavTabsCoordinates").invoke(navModel);
                    for(Target t:tabs) if(t.provider!=null) {
                        ComposeNodes.geometryNode(t.view,ComposeNodes.visibleNodes.invoke(ComposeNodes.delegate.get(t.view)),t.id);
                        Rect model=ComposeNodes.coordinatesBounds(t.view,coordinate);
                        if(model!=null && model.width()<screen.width()*.85f
                                && model.height()<screen.height()*.20f
                                && (measured==null || model.contains(measured.centerX(),measured.centerY())
                                && model.left<=measured.left+dp(10) && model.right>=measured.right-dp(10)))
                            return model;
                        break;
                    }
                }catch(ReflectiveOperationException|RuntimeException ignored){}
            }
            return measured;
        }

        private void updateTopActions() {
            if(gridMotion!=null || recentMotion!=null || categoryJump || detailRoot!=null || detailAwaiting)return;
            long now=SystemClock.uptimeMillis();
            if(now-lastTopLayout<90L)return;
            lastTopLayout=now;
            String selected=activeSection();
            if(!selected.isEmpty())section=selected;
            decor.getLocationOnScreen(location);
            screen.set(location[0],location[1],location[0]+decor.getWidth(),location[1]+decor.getHeight());
            List<Target> raw=new ArrayList<>();
            collectBubbleCandidates(decor,raw);
            syncTopActions(raw,true);
        }

        private void syncTopActions(List<Target> source,boolean move) {
            if(!section.equals(topActionSection)) {
                topActions.clear();
                topActionSection=section;
            }
            Rect nav=actualTopNav(source);
            if(nav==null){topActions.clear();measuredTopNav=null;return;}
            measuredTopNav=nav;
            int desiredCount="LIBRARY".equals(section)?2:1;
            List<Target> proposals=new ArrayList<>();
            for(Target t:source) {
                Rect r=t.bounds;
                boolean known=labelIs(t,MORE_OPTIONS)||labelIs(t,NEW_PLAYLIST)||isTopBubble(t);
                if(inside(t.view,topNav)||inside(t.view,player)
                        ||r.centerX()<nav.centerX()
                        ||r.centerY()>Math.max(nav.bottom+dp(48),screen.top+screen.height()*.18f)
                        ||r.height()>Math.max(dp(80),nav.height()*2)
                        ||r.width()>Math.max(dp(85),nav.height()*2)
                        ||r.width()<dp(16)||r.height()<dp(16))continue;
                // Section toolbars can live in the fragment's Compose host
                // rather than in the first View with APP_BAR. Use the whole
                // visible tree, with a compact far-right geometry fallback.
                if(known || r.centerX()>Math.max(nav.right,screen.left+screen.width()*.79f)
                        && r.centerY()<Math.max(nav.bottom+dp(24),screen.top+screen.height()*.14f)
                        && r.width()<=r.height()*1.8f && r.height()<=r.width()*1.8f)
                    proposals.add(t);
            }
            proposals.sort((a,b)->Integer.compare(a.bounds.centerX(),b.bounds.centerX()));
            Target playlist=null,overflow=null;
            for(Target t:proposals) {
                if(labelIs(t,NEW_PLAYLIST) && desiredCount==2)playlist=t;
                if(labelIs(t,MORE_OPTIONS) && (overflow==null ||
                        Math.abs(t.bounds.centerY()-nav.centerY())<Math.abs(overflow.bounds.centerY()-nav.centerY())))overflow=t;
            }
            if(overflow==null)for(int i=proposals.size()-1;i>=0;i--){
                Target t=proposals.get(i);
                if(t!=playlist && !labelIs(t,NEW_PLAYLIST)){overflow=t;break;}
            }
            if(desiredCount==2 && playlist==null && overflow!=null)
                for(int i=proposals.size()-1;i>=0;i--){
                    Target t=proposals.get(i);
                    if(t!=overflow && t.bounds.centerX()<overflow.bounds.centerX()
                            && Math.abs(t.bounds.centerY()-overflow.bounds.centerY())<=Math.max(dp(24),nav.height())
                            && t.bounds.width()>=overflow.bounds.width()*.5f){playlist=t;break;}
                }
            topActions.clear();
            if(playlist!=null)topActions.add(playlist);
            if(overflow!=null)topActions.add(overflow);
            if(!move || topActions.isEmpty() || detailRoot!=null || detailAwaiting)return;
            int gap=dp(10);
            if(topActions.size()==2) {
                int measured=topActions.get(1).bounds.left-topActions.get(0).bounds.right;
                if(measured>=dp(4) && measured<=dp(40))gap=measured;
            }
            int[] widths=new int[topActions.size()];
            for(int i=0;i<widths.length;i++)widths[i]=topActions.get(i).bounds.width();
            int[] positions=TopGeometry.bubbleLefts(nav.right,screen.right-dp(6),gap,widths);
            for(int i=0;i<widths.length;i++){
                Target t=topActions.get(i);
                int dx=positions[i]-t.bounds.left,dy=nav.centerY()-t.bounds.centerY();
                if(Math.abs(dx)<=1 && Math.abs(dy)<=1)continue;
                boolean changed;
                if(t.provider==null){
                    t.view.setTranslationX(t.view.getTranslationX()+dx);
                    t.view.setTranslationY(t.view.getTranslationY()+dy);
                    changed=true;
                } else changed=ComposeNodes.relocateBubble(t.view,t.id,t.bounds,dx,dy);
                if(changed){
                    // An app-bar Compose host can sit below the navigation
                    // bar in its original Android wrapper. Permit its real
                    // translated button to draw beyond that wrapper.
                    for(View v=t.view;v!=null && v!=decor && v!=tabHost;){
                        if(v instanceof ViewGroup && (v==t.view || inside(v,appBar) || v.getHeight()<nav.height()*3)){
                            ((ViewGroup)v).setClipChildren(false);
                            ((ViewGroup)v).setClipToPadding(false);
                        }
                        ViewParent parent=v.getParent();
                        v=parent instanceof View?(View)parent:null;
                    }
                    decor.postInvalidateOnAnimation();if(active)scheduleRefresh();
                }
            }
        }

        private boolean hasSearchHeader() {
            return visibleBounds(expandedHeader)!=null || visibleBounds(landingHeader)!=null && genreList!=null
                    || visibleBounds(localSearchHeader)!=null;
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
            // Do not allow the previous library card's ring to survive over
            // the transition. Arm the detail-page gate before invoking the click.
            if ((libraryGrid && isGridTile(selected)) ||
                    (detailRoot!=null && selected.detailRole==DetailRole.CARD)) {
                openingTile=selected;openingRoot=detailRoot;
                Target container=libraryGrid?gridContainer(selected):null;
                if(selected.provider==null && !hasDetailLabel(selected))selected.label=firstNativeText(selected.view,0);
                int position=container!=null&&container.provider==null&&container.view instanceof ViewGroup
                        ?adapterPosition((ViewGroup)container.view,selected.view):-1;
                openingReturn=new DetailReturn(selected,detailRoot,gridRoot,detailLabel(selected),section,position,container);
                detailAwaiting=true;detailEntryPending=false;
                detailBackRoot=null;pendingReturn=null;
                detailDeadline=SystemClock.uptimeMillis()+3500;
                cancelGridMotion();cancelDetailMotion();
                remembered.put(Zone.CONTENT,selected);
                active=false;current=null;draw();
                if(!selected.activate(AccessibilityNodeInfo.ACTION_CLICK)) restoreOpeningTile();
                else {
                    decor.postDelayed(()->{if(detailAwaiting)updateDetailState();},3500L);
                    decor.postInvalidateOnAnimation();
                }
                return;
            }
            if (!selected.readOnly) selected.activate(AccessibilityNodeInfo.ACTION_CLICK);
        }

        private boolean isOverflow(Target target) {
            if (target.provider == null) {
                try {
                    String name = target.view.getResources().getResourceEntryName(target.view.getId());
                    if ("action_overflow".equals(name) || "more_options".equals(name)) return true;
                } catch (RuntimeException ignored) {}
            }
            if(labelIs(target,NEW_PLAYLIST))return false;
            if(!topActions.isEmpty() && target.sameControl(topActions.get(topActions.size()-1))
                    && !labelIs(target,NEW_PLAYLIST))return true;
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

        // Known collection page classes from 7.0.0 / 1614. Search the
        // latest visible fragment first, not an underlying library fragment.
        private static boolean isDetailClass(String name) {
            return name.equals("com.apple.android.music.collection2.fragment.AlbumPageFragment")
                    || name.equals("com.apple.android.music.collection.mediaapi.fragment.AlbumFragment")
                    || name.equals("com.apple.android.music.collection.mediaapi.fragment.PlaylistFragment")
                    || name.equals("com.apple.android.music.collection.mediaapi.fragment.NewPlaylistFragment");
        }

        private View findDetailRoot(Object manager,int depth) throws ReflectiveOperationException {
            if(manager==null || depth>10)return null;
            Field field=null;
            for(Class<?> c=manager.getClass();c!=null && field==null;c=c.getSuperclass()) {
                try{field=c.getDeclaredField("c");}catch(NoSuchFieldException ignored){}
            }
            if(field==null)return null;
            field.setAccessible(true);Object store=field.get(manager);if(store==null)return null;
            Object added=store.getClass().getMethod("f").invoke(store);
            if(!(added instanceof List))return null;
            List<?> fragments=(List<?>)added;
            for(int i=fragments.size()-1;i>=0;i--){
                Object f=fragments.get(i);if(f==null)continue;
                Class<?> cls=f.getClass();Object view=cls.getMethod("getView").invoke(f);
                if(!(view instanceof View) || !((View)view).isShown()
                        || Boolean.TRUE.equals(cls.getMethod("isHidden").invoke(f)))continue;
                View child=findDetailRoot(cls.getMethod("getChildFragmentManager").invoke(f),depth+1);
                if(child!=null)return child;
                if(isDetailClass(cls.getName())){detailFragment=f;return (View)view;}
            }
            return null;
        }

        private void restoreOpeningTile(){
            detailAwaiting=false;detailEntryPending=false;
            Target previous=openingTile;openingTile=null;openingRoot=null;openingReturn=null;
            active=true;zone=Zone.CONTENT;current=previous;refresh(true);
        }

        // A real fragment transition, not a timed synthetic click, starts
        // automatic Play focus. Back is still dispatched to the unmodified app.
        private void updateDetailState(){
            View next=null;
            detailFragment=null;
            try{next=findDetailRoot(activity.getClass().getMethod("M").invoke(activity),0);}
            catch(ReflectiveOperationException|RuntimeException ignored){}
            long now=SystemClock.uptimeMillis();
            View previous=detailRoot;
            boolean changed=next!=previous;
            if(changed){
                cancelDetailMotion();detailBlocks.clear();detailTargets.clear();
                detailRoot=next;albumArtist="";albumDescription="";
                if(detailBackRoot!=null && previous==detailBackRoot){
                    detailBackRoot=null;detailEntryPending=false;
                    DetailReturn hop=detailHistory.peekLast();
                    if(hop!=null && (hop.root==next || (hop.root==null && next==null)
                            || (hop.root!=null && next!=null))){
                        pendingReturn=detailHistory.removeLast();
                        returnDeadline=now+4500L;
                        active=false;current=null;zone=Zone.CONTENT;draw();
                    }
                }
                if(detailAwaiting && next!=null && next!=openingRoot){
                    if(openingReturn!=null)detailHistory.addLast(openingReturn);
                    openingReturn=null;openingTile=null;openingRoot=null;
                    detailAwaiting=false;detailEntryPending=true;detailDeadline=now+3500L;
                    active=false;current=null;zone=Zone.CONTENT;draw();
                }else if(next!=null && pendingReturn==null && !detailAwaiting && active){
                    detailEntryPending=true;detailDeadline=now+3500L;
                    active=false;current=null;zone=Zone.CONTENT;draw();
                }else if(next==null && pendingReturn==null && !detailAwaiting){
                    detailEntryPending=false;
                }
            }
            if(detailBackRoot!=null && now>=detailBackDeadline)detailBackRoot=null;
            if(detailAwaiting&&now>=detailDeadline){restoreOpeningTile();return;}
            if(now-lastDetailTransitionCheck>=90L && (detailEntryPending || pendingReturn!=null)){
                lastDetailTransitionCheck=now;
                if(pendingReturn!=null)restoreDetailReturn(now);
                else if(detailEntryPending)firstDetailFocus(now>=detailDeadline);
            }
            if(detailAwaiting||detailEntryPending||pendingReturn!=null||detailBackRoot!=null)
                decor.postInvalidateDelayed(90L);
        }

        private Target detailControl(DetailRole role){
            for(DetailBlock b:detailBlocks)for(Target t:b.items)if(t.detailRole==role)return t;
            return null;
        }

        private boolean firstDetailFocus(boolean deadline){
            if(detailRoot==null){detailEntryPending=false;return false;}
            refresh(false);
            Target first=detailControl(DetailRole.PLAY);
            if(first==null && deadline){
                // Some collection pages lack Play; choose a real visible action only.
                if(!detailBlocks.isEmpty())first=shelfSelection(detailBlocks.get(0));
            }
            if(first==null){if(deadline)detailEntryPending=false;return false;}
            detailEntryPending=false;active=true;zone=Zone.CONTENT;current=first;draw();
            if(first.rawBounds.top<artworkViewport.top || first.rawBounds.bottom>artworkViewport.bottom){
                DetailMotion m=new DetailMotion(KeyEvent.KEYCODE_DPAD_UP,first);
                m.destination=first;m.container=detailContainer(first,false);detailMotion=m;
                decor.postOnAnimation(()->decor.postDelayed(()->alignDetail(m),80L));
            }
            return true;
        }

        private Target returnTile(DetailReturn hop){
            if(!hop.section.equals(section))return null;
            List<Target> candidates=hop.root==null?gridTiles:detailTargets;
            Target labelMatch=null;
            for(Target t:candidates){
                if(hop.root==null && (!libraryGrid || !inside(t.view,gridRoot)))continue;
                if(t.provider==null && !hasDetailLabel(t))t.label=firstNativeText(t.view,0);
                String label=detailLabel(t);
                if(t.sameControl(hop.tile) && (hop.label.equals(label)&&!hop.label.isEmpty()
                        || hop.label.isEmpty() && (hop.root!=null?detailRoot==hop.root:gridRoot==hop.grid)))return t;
                if(!hop.label.isEmpty() && hop.label.equals(label)
                        && (labelMatch==null||Math.abs(t.rawBounds.centerY()-hop.tile.rawBounds.centerY())<
                        Math.abs(labelMatch.rawBounds.centerY()-hop.tile.rawBounds.centerY())))labelMatch=t;
            }
            return labelMatch;
        }

        private void restoreDetailReturn(long now){
            DetailReturn hop=pendingReturn;
            if(hop==null)return;
            refresh(false);
            Target found=returnTile(hop);
            if(found!=null){
                pendingReturn=null;active=true;zone=Zone.CONTENT;current=found;
                mainReturn.put(section,found);remembered.put(Zone.CONTENT,found);draw();
                if(hop.root==null && !Rect.intersects(found.rawBounds,contentBounds)){
                    Target container=gridContainer(found);
                    if(container!=null)beginAlignment(found,container,KeyEvent.KEYCODE_DPAD_DOWN);
                }
                return;
            }
            if(hop.root==null && hop.section.equals(section) && libraryGrid && gridRoot!=null && hop.attempts++<20){
                Target container=hop.container==null?null:liveContainer(hop.container);
                if(container==null)for(Target c:scrollers)if(inside(c.view,gridRoot)
                        && c.rawBounds.height()>contentBounds.height()/2 && (c.provider!=null?ComposeNodes.hasVerticalScroll(c.view,c.id):c.view.canScrollVertically(1)||c.view.canScrollVertically(-1))){
                    container=c;break;
                }
                if(container!=null){
                    if(hop.adapterPosition>=0 && container.provider==null && hop.attempts==1){
                        try{
                            Object lm=container.view.getClass().getMethod("getLayoutManager").invoke(container.view);
                            lm.getClass().getMethod("scrollToPositionWithOffset",int.class,int.class).invoke(lm,
                                    hop.adapterPosition,Math.max(0,hop.tile.rawBounds.top-container.rawBounds.top));
                        }catch(ReflectiveOperationException|RuntimeException ignored){}
                    }else if(!hop.label.isEmpty() && hop.attempts%3==0){
                        // Normal Back preserves the native scroll state. If it
                        // was recreated, search forward from the visible grid
                        // by identity rather than choosing an unrelated tile.
                        if(container.provider!=null && ComposeNodes.canScrollDirection(container.view,container.id,1)
                                || container.provider==null&&container.view.canScrollVertically(1))
                            container.scrollPixels(Math.max(dp(48),contentBounds.height()*2/3));
                    }
                }
            }
            if(now>=returnDeadline){
                pendingReturn=null;active=true;zone=Zone.CONTENT;current=null;
                refresh(true);
            }
        }

        private static String cleanDetailText(Object text){
            return text==null?"":text.toString().replaceAll("<[^>]+>"," ").replaceAll("\\s+"," ").trim();
        }

        private void readAlbumHeader(){
            if(detailFragment==null||!detailFragment.getClass().getName().equals(
                    "com.apple.android.music.collection2.fragment.AlbumPageFragment"))return;
            try{
                Object model=detailFragment.getClass().getMethod("y1").invoke(detailFragment);
                Object album=model.getClass().getMethod("getCurrentAlbum").invoke(model);
                if(album!=null){
                    albumArtist=cleanDetailText(album.getClass().getMethod("getSubtitle").invoke(album));
                    albumDescription=cleanDetailText(album.getClass().getMethod("getDescription").invoke(album));
                }
            }catch(ReflectiveOperationException|RuntimeException ignored){}
        }

        private int nativeDetailId(Target t){
            if(t.provider!=null)return 0;
            int id=t.view.getId();
            if(id==DETAIL_ARTIST || id==DETAIL_DESCRIPTION || id==DETAIL_TRACK || id==DETAIL_PLAY
                    || id==DETAIL_PLAY_KNOCKOUT || id==DETAIL_PLAY_UBER || id==DETAIL_HEADER_PLAY
                    || id==DETAIL_PLAYBACK || id==0x7f0a0624 || id==0x7f0a0633
                    || id==0x7f0a0645 || id==0x7f0a0655 || id==0x7f0a0654 || id==0x7f0a0651
                    || id==0x7f0a0652 || id==0x7f0a0891 || id==0x7f0a0892)return id;
            return 0;
        }

        private boolean excludedDetailAction(Target t){
            return labelIs(t,MORE_OPTIONS)
                    || t.provider==null && (t.view.getId()==0x7f0a0b0c || t.view.getId()==0x7f0a076c
                    || t.view.getId()==0x7f0a0623 || t.view.getId()==0x7f0a0634);
        }

        private boolean hasDetailLabel(Target t){
            return t.label!=null && t.label.toString().trim().length()>0;
        }

        private boolean detailHeading(Target t){
            int id=nativeDetailId(t);
            if(t.heading || id==0x7f0a0655 || id==0x7f0a0654 || id==0x7f0a0651)return true;
            if(!hasDetailLabel(t))return false;
            String label=t.label.toString().trim().toLowerCase(java.util.Locale.ROOT);
            return DetailGeometry.isShelfHeading(label);
        }

        private boolean detailPlay(Target t){
            int id=nativeDetailId(t);
            return id==DETAIL_PLAY||id==DETAIL_PLAY_KNOCKOUT||id==DETAIL_PLAY_UBER
                    ||id==DETAIL_HEADER_PLAY||id==DETAIL_PLAYBACK||labelIs(t,DETAIL_PLAY_LABEL)
                    ||labelIs(t,0x7f1407dc)||labelIs(t,0x7f140244)
                    ||hasDetailLabel(t) && ("play".equalsIgnoreCase(t.label.toString().trim())
                    ||"wiedergabe".equalsIgnoreCase(t.label.toString().trim())
                    ||"wiedergeben".equalsIgnoreCase(t.label.toString().trim()));
        }

        private boolean detailShuffle(Target t){
            int id=t.provider==null?t.view.getId():0;
            String label=detailLabel(t).toLowerCase(java.util.Locale.ROOT);
            return id==0x7f0a01ad||id==0x7f0a01ae||id==0x7f0a01af
                    ||labelIs(t,0x7f140a0e)||labelIs(t,0x7f140a0f)
                    ||label.equals("shuffle play")||label.equals("zufällige wiedergabe")||label.equals("zufällig wiedergeben");
        }

        private boolean detailDownload(Target t){
            int id=t.provider==null?t.view.getId():0;
            String label=detailLabel(t).toLowerCase(java.util.Locale.ROOT);
            return id==0x7f0a0316||id==0x7f0a0071||id==0x7f0a0317||id==0x7f0a0a48
                    ||id==0x7f0a0a49||id==0x7f0a0a4a
                    ||labelIs(t,0x7f14046d)||labelIs(t,0x7f140229)||labelIs(t,0x7f14022a)
                    ||labelIs(t,0x7f140246)||labelIs(t,0x7f140247)
                    ||label.startsWith("download")||label.startsWith("herunterladen")
                    ||label.contains("album herunterladen")||label.contains("playlist herunterladen")
                    ||label.equals("geladen")||label.equals("heruntergeladen");
        }

        private CharSequence firstNativeText(View v,int depth){
            if(depth>6||v==null||!v.isShown())return null;
            if(v instanceof android.widget.TextView){
                CharSequence text=((android.widget.TextView)v).getText();
                if(text!=null&&text.length()>0)return text;
            }
            if(v instanceof ViewGroup){
                ViewGroup g=(ViewGroup)v;
                for(int i=0;i<g.getChildCount();i++){
                    CharSequence text=firstNativeText(g.getChildAt(i),depth+1);
                    if(text!=null)return text;
                }
            }
            return null;
        }

        private String detailLabel(Target t){
            if(t==null || t.label==null)return "";
            return t.label.toString().trim();
        }

        private boolean sameDetail(Target a,Target b){
            if(a==null||b==null)return false;
            if(a.sameControl(b)) {
                String x=detailLabel(a),y=detailLabel(b);
                return x.isEmpty() || y.isEmpty() || x.equals(y);
            }
            return a.view==b.view && !detailLabel(a).isEmpty() && detailLabel(a).equals(detailLabel(b))
                    && a.detailRole==b.detailRole;
        }

        private Target stableDetail(Target previous){
            if(previous==null)return null;
            Target same=null;
            for(Target t:detailTargets){
                if(t.sameControl(previous) && sameDetail(t,previous))return t;
                if(!detailLabel(previous).isEmpty() && detailLabel(previous).equals(detailLabel(t))
                        && previous.detailRole==t.detailRole && (same==null
                        ||Math.abs(t.rawBounds.centerY()-previous.rawBounds.centerY())<
                        Math.abs(same.rawBounds.centerY()-previous.rawBounds.centerY())))same=t;
            }
            return same;
        }

        private boolean containsDetail(Target container,Target item){
            if(container.provider==null)return inside(item.view,container.view) && container.view!=item.view;
            return item.provider!=null && container.view==item.view && container.id!=item.id
                    && ComposeNodes.descendsFrom(container.view,container.id,item.id);
        }

        private static boolean nativeHorizontalShelf(View v){
            // Native RecyclerView LayoutManager orientation remains true
            // even if all the cards currently fit within the viewport.
            if(!(v instanceof ViewGroup))return false;
            try{
                Object lm=v.getClass().getMethod("getLayoutManager").invoke(v);
                return lm!=null && Boolean.TRUE.equals(lm.getClass().getMethod("canScrollHorizontally").invoke(lm));
            }catch(ReflectiveOperationException|RuntimeException ex){return false;}
        }

        private boolean scrollableDetail(Target t,boolean horizontal){
            return t.provider!=null?ComposeNodes.hasAxisScroll(t.view,t.id,horizontal):
                    horizontal?(t.view.canScrollHorizontally(1)||t.view.canScrollHorizontally(-1)||nativeHorizontalShelf(t.view)):
                    (t.view.canScrollVertically(1)||t.view.canScrollVertically(-1));
        }

        private Target detailContainer(Target item,boolean horizontal){
            java.util.Map<Target,Target> cache=horizontal?horizontalContainers:verticalContainers;
            if(cache.containsKey(item))return cache.get(item);
            Target best=null;
            for(Target t:scrollers) {
                if(!inside(t.view,navigationRoot)||!scrollableDetail(t,horizontal))continue;
                if(!containsDetail(t,item))continue;
                if(best==null||t.area()<best.area())best=t;
            }
            // Compose semantics may merge a descendant into its clickable
            // card: use the measured container only if the tree lookup fails.
            if(best==null && item.provider!=null)for(Target t:scrollers) {
                if(t.view!=item.view||!scrollableDetail(t,horizontal)
                        || !Rect.intersects(t.rawBounds,item.rawBounds)||t.id==item.id)continue;
                if(horizontal && (t.rawBounds.height()>item.rawBounds.height()+dp(96)
                        ||Math.abs(t.rawBounds.centerY()-item.rawBounds.centerY())>dp(60)))continue;
                if(best==null||t.area()<best.area())best=t;
            }
            if(best==null && !horizontal)for(Target t:scrollers) {
                if(inside(t.view,navigationRoot)&&scrollableDetail(t,false)
                        &&(best==null||t.area()>best.area()))best=t;
            }
            cache.put(item,best);
            return best;
        }

        private void rememberLibraryGap(){
            if(!libraryGrid || gridRoot==null)return;
            int gap=Integer.MAX_VALUE;
            for(Target a:gridTiles)for(Target b:gridTiles) {
                int d=b.rawBounds.left-a.rawBounds.right;
                if(d>0 && d<=dp(40) && Math.abs(a.rawBounds.top-b.rawBounds.top)<=dp(8))gap=Math.min(gap,d);
            }
            if(gap!=Integer.MAX_VALUE)libraryTileGap=gap;
        }

        private static boolean sameRow(Rect a,Rect b,int tolerance){
            return Math.abs(a.top-b.top)<=tolerance ||
                    Math.abs(a.centerY()-b.centerY())<=tolerance;
        }

        private boolean detailCard(Target t,Target shelf){
            Rect r=t.rawBounds;
            return shelf!=null && !excludedDetailAction(t) && r.height()>dp(22)
                    && (hasDetailLabel(t)||r.width()>dp(70)) ||
                    r.width()>=screen.width()*.11f && r.width()<=screen.width()*.48f
                    && r.height()>Math.max(dp(65),r.width()*.35f);
        }

        private void appendDetailBlock(Target t){
            DetailBlock block=new DetailBlock();block.items.add(t);
            detailBlocks.add(block);detailTargets.add(t);
        }

        private void buildDetailBlocks(List<Target> raw){
            detailBlocks.clear();detailTargets.clear();
            horizontalContainers.clear();verticalContainers.clear();
            if(detailRoot==null)return;
            readAlbumHeader();
            List<Target> candidates=new ArrayList<>(), headings=new ArrayList<>();
            for(Target t:raw){
                if(t.zone!=Zone.CONTENT||!inside(t.view,detailRoot)||excludedDetailAction(t)
                        || t.readOnly || !t.has(AccessibilityNodeInfo.ACTION_CLICK))continue;
                if(t.rawBounds.height()<dp(10)|| t.rawBounds.width()<dp(12))continue;
                if(t.provider==null && !hasDetailLabel(t)){
                    View title=t.view.findViewById(DETAIL_TITLE);
                    t.label=title instanceof android.widget.TextView?((android.widget.TextView)title).getText():firstNativeText(t.view,0);
                }
                if(detailHeading(t))headings.add(t);
                else candidates.add(t);
            }
            for(Target t:detailText)if(detailHeading(t) && inside(t.view,detailRoot)){
                headings.add(t);
            }
            candidates.sort((a,b)->{int v=Integer.compare(a.rawBounds.top,b.rawBounds.top);
                return v!=0?v:Integer.compare(a.rawBounds.left,b.rawBounds.left);});
            Target play=null,artist=null,description=null;
            boolean exactArtist=false;
            for(Target t:candidates){
                int id=nativeDetailId(t);
                if(detailPlay(t) && detailContainer(t,true)==null
                        && (play==null || t.rawBounds.top<play.rawBounds.top))play=t;
                if(id==DETAIL_ARTIST || id==0x7f0a0633 || id==0x7f0a0645){
                    if(artist==null||t.rawBounds.top<artist.rawBounds.top)artist=t;
                    exactArtist=true;
                }
                if(!albumArtist.isEmpty() && cleanDetailText(t.label).equalsIgnoreCase(albumArtist)
                        && !t.readOnly && t.rawBounds.height()<dp(100) && t.rawBounds.width()<screen.width()*.70f
                        && (artist==null||t.rawBounds.top<artist.rawBounds.top)){
                    artist=t;exactArtist=true;
                }
                if(id==DETAIL_DESCRIPTION || id==0x7f0a0624 || id==0x7f0a0891 || id==0x7f0a0892)description=t;
                String label=cleanDetailText(t.label);
                if(albumDescription.length()>=24 && label.length()>=24
                        && albumDescription.regionMatches(true,0,label,0,Math.min(32,Math.min(label.length(),albumDescription.length())))
                        && (description==null||t.rawBounds.top<description.rawBounds.top))description=t;
            }
            // Compose merges text with click semantics, without resource IDs.
            // Only use the text links in the header immediately before Play.
            if(play!=null){
                int firstTrackTop=Integer.MAX_VALUE;
                for(Target t:candidates)if(nativeDetailId(t)==DETAIL_TRACK)firstTrackTop=Math.min(firstTrackTop,t.rawBounds.top);
                for(Target t:candidates) {
                    Rect r=t.rawBounds;String label=detailLabel(t);
                    if(t==play||t==artist||t==description||detailShuffle(t)||detailDownload(t)||label.isEmpty()||r.top>=firstTrackTop
                            ||r.centerY()>play.rawBounds.centerY()-dp(4)||r.height()>screen.height()*.28f
                            ||detailContainer(t,true)!=null||detailHeading(t)||labelIs(t,DETAIL_FULL_ALBUM))continue;
                    boolean descriptive=label.length()>65 || label.contains("\n") && label.length()>38;
                    if(description==null && descriptive)description=t;
                    if(artist==null && !descriptive && r.height()<dp(72)
                            && r.width()<screen.width()*.8f)artist=t;
                }
                // More specific native header text wins; otherwise the last
                // compact clickable text above the description/Play is the link.
                if(artist==null || !exactArtist){
                    Target compact=null;int maxY=description!=null?description.rawBounds.top:play.rawBounds.top;
                    for(Target t:candidates){
                        Rect r=t.rawBounds;String label=detailLabel(t);
                        if(t==play|| t==description||detailShuffle(t)||detailDownload(t)||label.length()==0||label.length()>65||label.contains("\n")
                                ||r.bottom>maxY+dp(4)||r.height()>dp(65)||r.width()>screen.width()*.65f
                                ||detailContainer(t,true)!=null||detailHeading(t))continue;
                        if(compact==null || r.bottom>compact.rawBounds.bottom)compact=t;
                    }
                    if(compact!=null)artist=compact;
                }
                if(artist!=null&&description==null){
                    for(Target t:candidates)if(t!=play&&t!=artist&&!detailShuffle(t)&&!detailDownload(t)&&hasDetailLabel(t)
                            && t.rawBounds.top>=artist.rawBounds.bottom-dp(3)
                            &&t.rawBounds.bottom<=play.rawBounds.top+dp(8)
                            &&t.rawBounds.width()>=screen.width()*.26f
                            &&detailLabel(t).length()>25){description=t;break;}
                }
            }
            if(artist!=null&&play!=null&&artist.rawBounds.centerY()>play.rawBounds.centerY())artist=null;
            if(description!=null&&play!=null&&description.rawBounds.centerY()>play.rawBounds.centerY()+dp(8))description=null;
            if(artist!=null){artist.detailRole=DetailRole.ARTIST;appendDetailBlock(artist);}
            // Description remains a genuine action when present, but the
            // direct Play ↔ Artist route never stops on it.
            if(description!=null&&description!=artist){description.detailRole=DetailRole.DESCRIPTION;appendDetailBlock(description);}
            Target shuffle=null,download=null;
            if(play!=null){
                int leftDistance=Integer.MAX_VALUE,rightDistance=Integer.MAX_VALUE;
                for(Target t:candidates){
                    if(t==play||t==artist||t==description||detailContainer(t,true)!=null
                            || Math.abs(t.rawBounds.centerY()-play.rawBounds.centerY())>Math.max(dp(30),play.rawBounds.height()/2))continue;
                    int dx=t.rawBounds.centerX()-play.rawBounds.centerX();
                    if(dx<0 && detailShuffle(t) && -dx<leftDistance){shuffle=t;leftDistance=-dx;}
                    if(dx>0 && detailDownload(t) && dx<rightDistance){download=t;rightDistance=dx;}
                }
                // Icon-only buttons can expose no translated label, but must
                // be compact and aligned immediately beside the Play button.
                for(Target t:candidates){
                    if(t==play||t==artist||t==description||hasDetailLabel(t)
                            ||t.rawBounds.height()>play.rawBounds.height()+dp(12)
                            ||t.rawBounds.width()>Math.max(dp(80),play.rawBounds.width())
                            ||Math.abs(t.rawBounds.centerY()-play.rawBounds.centerY())>dp(16)
                            ||detailContainer(t,true)!=null)continue;
                    int dx=t.rawBounds.centerX()-play.rawBounds.centerX();
                    if(dx<0 && shuffle==null)shuffle=t;
                    if(dx>0 && download==null)download=t;
                }
                DetailBlock controls=new DetailBlock();
                if(shuffle!=null){shuffle.detailRole=DetailRole.SHUFFLE;controls.items.add(shuffle);}
                play.detailRole=DetailRole.PLAY;controls.items.add(play);
                if(download!=null){download.detailRole=DetailRole.DOWNLOAD;controls.items.add(download);}
                detailBlocks.add(controls);detailTargets.addAll(controls.items);
            }
            List<DetailBlock> body=new ArrayList<>();
            for(Target t:candidates){
                if(t==artist||t==description||t==play||t==shuffle||t==download)continue;
                Rect r=t.rawBounds;
                if(play!=null&&r.centerY()<=play.rawBounds.centerY()+dp(4))continue;
                Target shelf=detailContainer(t,true);
                int id=nativeDetailId(t);
                if(id==DETAIL_ARTIST||id==DETAIL_DESCRIPTION
                        ||r.width()<dp(120)&&r.height()<dp(100)
                        &&(detailPlay(t)||detailShuffle(t)||detailDownload(t)))continue;
                if(labelIs(t,DETAIL_FULL_ALBUM)||DetailGeometry.isCompleteAlbum(detailLabel(t))){t.detailRole=DetailRole.LINK;}
                else if(detailCard(t,shelf))t.detailRole=DetailRole.CARD;
                else if(id==DETAIL_TRACK || r.width()>=screen.width()*.45f
                        && r.height()<screen.height()*.23f && !t.readOnly)t.detailRole=DetailRole.TRACK;
                else if(hasDetailLabel(t)&&!t.readOnly&&r.width()>=screen.width()*.12f
                        && r.height()<screen.height()*.18f)t.detailRole=DetailRole.LINK;
                else continue;
                // Ignore compact nested affordances inside a playable title or
                // card; horizontal navigation can still reach the row menu.
                boolean nested=false;
                for(Target other:candidates)if(other!=t&&other!=play&&other!=artist&&other!=description
                        &&other.rawBounds.contains(r)&&other.area()>t.area()*1.4
                        &&other.rawBounds.height()<screen.height()*.42f
                        && (nativeDetailId(other)==DETAIL_TRACK||other.rawBounds.width()>=screen.width()*.45f)
                        && (other.provider==null?inside(t.view,other.view):other.view==t.view)){
                    nested=true;break;
                }
                if(nested&&t.detailRole!=DetailRole.CARD)continue;
                if(t.detailRole==DetailRole.CARD && shelf!=null){
                    for(Target other:candidates)if(other!=t&&other!=play&&other!=artist
                            &&other.rawBounds.contains(r)&&other.area()>t.area()*1.7
                            &&other.rawBounds.width()<screen.width()*.80f
                            &&detailContainer(other,true)==shelf
                            &&(other.provider==null?inside(t.view,other.view):other.view==t.view)){
                        nested=true;break;
                    }
                    if(nested)continue;
                }
                DetailBlock block=null;
                if(t.detailRole==DetailRole.CARD)for(DetailBlock b:body){
                    if(b.items.get(0).detailRole!=DetailRole.CARD)continue;
                    if(shelf!=null && b.shelf!=null && shelf.sameControl(b.shelf) ||
                            shelf==null && b.shelf==null && sameRow(r,b.items.get(0).rawBounds,dp(14))){
                        block=b;break;
                    }
                }
                if(block==null){block=new DetailBlock();block.shelf=shelf;body.add(block);}
                block.items.add(t);
            }
            finishShelfBlocks(body,headings);
        }

        private Target shelfHeading(DetailBlock b,List<Target> headings){
            Target closest=null;int nearest=Integer.MAX_VALUE;
            for(Target t:headings){
                if(!hasDetailLabel(t)||t.rawBounds.height()>dp(85))continue;
                int d=b.top()-t.rawBounds.bottom;
                // The title is metadata; do not add it to detailTargets even
                // when the app offers a separate "see all" click action.
                if(d>=-dp(4)&&d<=dp(120)&&d<nearest){closest=t;nearest=d;}
            }
            return closest;
        }

        private void finishShelfBlocks(List<DetailBlock> body,List<Target> headings){
            body.sort((a,b)->{int d=Integer.compare(a.top(),b.top());return d!=0?d:
                    Integer.compare(a.items.get(0).rawBounds.left,b.items.get(0).rawBounds.left);});
            for(DetailBlock b:body){
                b.items.sort((a,c)->Integer.compare(a.rawBounds.left,c.rawBounds.left));
                if(b.carousel()){
                    b.key=resolveShelfKey(b,shelfHeading(b,headings));
                    ShelfMemory m=shelfMemory.get(b.key);
                    if(m==null){m=new ShelfMemory();shelfMemory.put(b.key,m);}
                    if(m.anchorOffset==Integer.MIN_VALUE){
                        int left=b.shelf!=null?b.shelf.rawBounds.left:contentBounds.left;
                        // If the first visible card is clipped at the left
                        // edge, align to the shelf start, not the clipped card.
                        m.anchorOffset=Math.max(0,b.items.get(0).rawBounds.left-left);
                    }
                }
                detailBlocks.add(b);detailTargets.addAll(b.items);
            }
        }

        private void buildMainShelfBlocks(List<Target> raw){
            detailBlocks.clear();detailTargets.clear();
            horizontalContainers.clear();verticalContainers.clear();
            List<Target> headings=new ArrayList<>(), real=new ArrayList<>();
            for(Target t:raw){
                if(t.zone!=Zone.CONTENT||t.readOnly||!t.has(AccessibilityNodeInfo.ACTION_CLICK)
                        ||!inside(t.view,navigationRoot)||excludedDetailAction(t))continue;
                if(t.provider==null&&!hasDetailLabel(t))t.label=firstNativeText(t.view,0);
                if(detailHeading(t)){headings.add(t);continue;}
                if(t.rawBounds.width()<dp(22)||t.rawBounds.height()<dp(18))continue;
                real.add(t);
            }
            for(Target t:detailText)if(detailHeading(t)&&inside(t.view,navigationRoot))headings.add(t);
            real.sort((a,b)->{int dy=Integer.compare(a.rawBounds.top,b.rawBounds.top);return dy!=0?dy:Integer.compare(a.rawBounds.left,b.rawBounds.left);});
            List<DetailBlock> blocks=new ArrayList<>();
            for(Target t:real){
                Target shelf=detailContainer(t,true);
                boolean tile=detailCard(t,shelf);
                Rect r=t.rawBounds;
                // Omit a nested click (e.g. a three-dot or play overlay on
                // an artwork card), but retain the card's real click target.
                boolean nested=false;
                for(Target other:real)if(other!=t&&other.rawBounds.contains(r)
                        &&other.area()>t.area()*1.7&&other.rawBounds.height()<screen.height()*.70f
                        &&(other.provider==null?inside(t.view,other.view):other.view==t.view)
                        && detailContainer(other,true)==shelf){nested=true;break;}
                if(nested)continue;
                if(r.width()>=screen.width()*.93f&&r.height()>screen.height()*.65f)continue;
                DetailBlock block=null;
                t.detailRole=tile?DetailRole.CARD:DetailRole.LINK;
                if(tile)for(DetailBlock b:blocks)if(b.carousel()
                        &&(shelf!=null && b.shelf!=null && shelf.sameControl(b.shelf)
                        || shelf==null && b.shelf==null && sameRow(r,b.items.get(0).rawBounds,dp(14)))){
                    block=b;break;
                }
                if(block==null){block=new DetailBlock();block.shelf=tile?shelf:null;blocks.add(block);}
                block.items.add(t);
            }
            finishShelfBlocks(blocks,headings);
        }

        private String resolveShelfKey(DetailBlock b,Target heading){
            String physical=null;
            if(b.shelf!=null){
                if(b.shelf.provider==null){
                    // Nested native RecyclerViews can be recycled. Use the
                    // parent adapter slot where available, not only the object.
                    for(Target s:scrollers)if(s.provider==null && s.view instanceof ViewGroup
                            && s.view!=b.shelf.view && inside(b.shelf.view,s.view)){
                        int pos=adapterPosition((ViewGroup)s.view,b.shelf.view);
                        if(pos>=0){physical="native:"+System.identityHashCode(s.view)+":"+pos;break;}
                    }
                }
                if(physical==null)physical="shelf:"+System.identityHashCode(b.shelf.view)+":"+b.shelf.id;
            }
            String key=heading==null||detailLabel(heading).isEmpty()?null:navigationScope+":heading:"+detailLabel(heading);
            String alias=physical==null?null:navigationScope+":"+physical;
            String known=alias==null?null:shelfAliases.get(alias);
            if(known!=null && key==null)key=known;
            if(key==null){
                // A lazy Compose shelf can be recreated after scrolling
                // vertically. Retain the mapping using the visible selection.
                String match=null;
                for(java.util.Map.Entry<String,ShelfMemory> e:shelfMemory.entrySet())
                    if(e.getKey().startsWith(navigationScope+":") && e.getValue().selected!=null)for(Target item:b.items)
                        if(!detailLabel(item).isEmpty()&&detailLabel(item).equals(detailLabel(e.getValue().selected))){
                            if(match==null||match.equals(e.getKey()))match=e.getKey();else match="";
                        }
                if(match!=null&&!match.isEmpty())key=match;
            }
            if(key==null)key=navigationScope+":"+(physical==null?"row:"+detailLabel(b.items.get(0)):physical);
            if(alias!=null)shelfAliases.put(alias,key);
            return key;
        }

        private DetailBlock blockFor(Target t){
            for(DetailBlock b:detailBlocks)for(Target item:b.items)if(sameDetail(item,t))return b;
            return null;
        }

        private Target shelfSelection(DetailBlock b){
            if(b.headerControls()){
                List<DetailRole> roles=new ArrayList<>();
                for(Target t:b.items)roles.add(t.detailRole);
                return b.items.get(DetailGeometry.primaryHeader(roles));
            }
            if(b.key!=null){
                ShelfMemory m=shelfMemory.get(b.key);
                if(m!=null&&m.selected!=null)for(Target t:b.items)if(sameDetail(t,m.selected))return t;
            }
            return b.items.get(0);
        }

        private void rememberShelf(Target t){
            DetailBlock b=blockFor(t);
            if(b!=null && b.key!=null)shelfMemory.get(b.key).selected=t;
        }

        private boolean detailNavigation(int key){
            if(navigationRoot==null||zone!=Zone.CONTENT||current==null||!inside(current.view,navigationRoot))return false;
            if(detailEntryPending)return true;
            if(detailMotion!=null){if(detailKeys.size()<6)detailKeys.addLast(key);return true;}
            DetailBlock block=blockFor(current);
            boolean horizontal=key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT;
            if(block!=null && block.headerControls() && horizontal){
                int i=block.items.indexOf(current);
                if(i<0)for(int n=0;n<block.items.size();n++)if(sameDetail(block.items.get(n),current)){i=n;break;}
                int next=DetailGeometry.adjacentHeader(i,block.items.size(),key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
                if(next>=0){current=block.items.get(next);draw();}
                return true;
            }
            if(detailRoot!=null && !horizontal && current.detailRole==DetailRole.ARTIST
                    && key==KeyEvent.KEYCODE_DPAD_DOWN){
                Target play=detailControl(DetailRole.PLAY);
                if(play!=null){startDetailDestination(key,play);return true;}
            }
            if(detailRoot!=null && !horizontal && block!=null && block.headerControls()
                    && key==KeyEvent.KEYCODE_DPAD_UP){
                Target artist=detailControl(DetailRole.ARTIST);
                if(artist==null)artist=detailControl(DetailRole.DESCRIPTION);
                if(artist!=null){startDetailDestination(key,artist);return true;}
            }
            if(horizontal && (block==null||!block.carousel())){
                // Track overflow or an optional genuinely clickable header
                // description remains reachable, but captions never are.
                if(detailRoot!=null && current.detailRole==DetailRole.ARTIST && key==KeyEvent.KEYCODE_DPAD_RIGHT){
                    Target desc=detailControl(DetailRole.DESCRIPTION);
                    if(desc!=null){startDetailDestination(KeyEvent.KEYCODE_DPAD_DOWN,desc);return true;}
                }
                Target next=null;int best=Integer.MAX_VALUE;boolean right=key==KeyEvent.KEYCODE_DPAD_RIGHT;
                for(Target t:targets){
                    if(t.zone!=Zone.CONTENT||!inside(t.view,navigationRoot)||t.sameControl(current)
                            ||t.readOnly||!t.has(AccessibilityNodeInfo.ACTION_CLICK)||detailHeading(t)
                            ||Math.abs(t.rawBounds.centerY()-current.rawBounds.centerY())>dp(24))continue;
                    int delta=t.rawBounds.centerX()-current.rawBounds.centerX();
                    if((right?delta>0:delta<0)&&Math.abs(delta)<best){next=t;best=Math.abs(delta);}
                }
                if(next!=null){current=next;draw();}
                return true;
            }
            if(block==null && !horizontal){
                Target row=null;int distance=Integer.MAX_VALUE;
                for(DetailBlock b:detailBlocks)for(Target t:b.items){
                    int d=Math.abs(t.rawBounds.centerY()-current.rawBounds.centerY());
                    if((t.rawBounds.contains(current.rawBounds)||d<=dp(20))&&d<distance){row=t;distance=d;}
                }
                if(row!=null){current=row;block=blockFor(row);}
            }
            DetailMotion m=new DetailMotion(key,current);
            if(horizontal&&block!=null){m.container=block.shelf;m.shelfKey=block.key;rememberShelf(current);}
            else {m.container=detailContainer(current,false);if(block!=null&&block.carousel()){m.shelfKey=block.key;rememberShelf(current);}}
            m.estimatedAxis=horizontal?current.rawBounds.centerX():current.rawBounds.centerY();
            if(!horizontal && detailRoot==null && key==KeyEvent.KEYCODE_DPAD_UP
                    && block!=null && detailBlocks.indexOf(block)==0 && !canDetailScroll(m.container,false,-1)){
                switchZone(hasSearchHeader()?Zone.SEARCH_HEADER:Zone.TOP);return true;
            }
            detailMotion=m;seekDetail(m);return true;
        }

        private void startDetailDestination(int key,Target destination){
            DetailMotion m=new DetailMotion(key,current);
            m.destination=destination;m.container=detailContainer(destination,false);detailMotion=m;
            current=destination;draw();
            decor.postOnAnimation(()->decor.postDelayed(()->alignDetail(m),80L));
        }

        private Target findDetailNext(DetailMotion m){
            Target origin=stableDetail(m.origin);
            DetailBlock block=origin==null?null:blockFor(origin);
            if(block==null && m.shelfKey!=null)for(DetailBlock b:detailBlocks)
                if(m.shelfKey.equals(b.key)){block=b;break;}
            if(!m.horizontal()&&block!=null){
                if(block.headerControls() && m.sign()<0){
                    Target artist=detailControl(DetailRole.ARTIST);
                    if(artist!=null)return artist;
                }
                int next=DetailGeometry.adjacent(detailBlocks.indexOf(block),detailBlocks.size(),m.sign());
                if(next>=0)return shelfSelection(detailBlocks.get(next));
                return null;
            }
            if(m.horizontal()&&block!=null&&origin!=null){
                int i=0;while(i<block.items.size()&&!sameDetail(block.items.get(i),origin))i++;
                int next=DetailGeometry.adjacent(i,block.items.size(),m.sign());
                if(next>=0)return block.items.get(next);
                return null;
            }
            // Lazy list may detach the origin while revealing the neighbouring
            // item. Compare against its estimated shifted center, not the old screen y.
            Target best=null;int distance=Integer.MAX_VALUE;
            for(DetailBlock b:detailBlocks){
                if(m.horizontal() && (m.shelfKey==null||!m.shelfKey.equals(b.key)))continue;
                if(!m.horizontal() && m.shelfKey!=null && m.shelfKey.equals(b.key))continue;
                List<Target> values=m.horizontal()?b.items:java.util.Collections.singletonList(shelfSelection(b));
                for(Target t:values){
                    int axis=m.horizontal()?t.rawBounds.centerX():t.rawBounds.centerY();
                    int d=m.sign()*(axis-m.estimatedAxis);
                    if(d>dp(3)&&d<distance){best=t;distance=d;}
                }
            }
            return best;
        }

        private boolean canDetailScroll(Target t,boolean horizontal,int sign){
            if(t==null)return false;
            if(t.provider!=null)return ComposeNodes.canAxisScroll(t.view,t.id,horizontal,sign);
            return horizontal?t.view.canScrollHorizontally(sign):t.view.canScrollVertically(sign);
        }

        private boolean scrollDetailPixels(Target t,boolean horizontal,int pixels){
            if(t==null||pixels==0||!canDetailScroll(t,horizontal,pixels>0?1:-1))return false;
            if(t.provider!=null)return ComposeNodes.scrollAxisBy(t.view,t.id,horizontal,pixels);
            t.view.scrollBy(horizontal?pixels:0,horizontal?0:pixels);return true;
        }

        private void seekDetail(DetailMotion m){
            if(detailMotion!=m||!active||zone!=Zone.CONTENT||navigationRoot==null)return;
            Target next=findDetailNext(m);
            if(next!=null){
                m.destination=next;current=next;rememberShelf(next);draw();
                // Paint focus on the newly selected real control before moving
                // either the main list or the horizontal carousel.
                decor.postOnAnimation(()->decor.postDelayed(()->alignDetail(m),80L));
                return;
            }
            if(m.attempts++>=10||!canDetailScroll(m.container,m.horizontal(),m.sign())){
                finishDetail(m);return;
            }
            int size=m.horizontal()?m.origin.rawBounds.width():m.origin.rawBounds.height();
            int viewport=m.horizontal()?contentBounds.width():contentBounds.height();
            // Reveal enough of the next shelf/complete-album link in one
            // scroll; do not creep forward by half a track, then reverse.
            int step=m.sign()*DetailGeometry.seekDistance(size,viewport,dp(48),m.attempts);
            Target anchor=stableDetail(m.origin);
            if(anchor==null && !detailTargets.isEmpty())anchor=detailTargets.get(0);
            m.seekAnchor=anchor;
            m.seekAnchorAxis=anchor==null?0:m.horizontal()?anchor.rawBounds.centerX():anchor.rawBounds.centerY();
            m.requestedStep=step;
            if(!scrollDetailPixels(m.container,m.horizontal(),step)){finishDetail(m);return;}
            afterDetailScroll(m,()->{
                Target live=stableDetail(m.seekAnchor);
                int actual=live==null?m.requestedStep:m.seekAnchorAxis-(m.horizontal()?live.rawBounds.centerX():live.rawBounds.centerY());
                m.estimatedAxis-=actual;
                // Lazy Compose can rebuild the same shelf with a different
                // node ID. Refresh its native scroll action before the next seek.
                Target liveOrigin=stableDetail(m.origin);
                if(liveOrigin!=null){
                    Target fresh=detailContainer(liveOrigin,m.horizontal());
                    if(fresh!=null)m.container=fresh;
                }else if(m.horizontal() && m.shelfKey!=null){
                    for(DetailBlock b:detailBlocks)if(m.shelfKey.equals(b.key)&&b.shelf!=null){m.container=b.shelf;break;}
                }else if(!m.horizontal()&&!detailTargets.isEmpty()){
                    Target fresh=detailContainer(detailTargets.get(0),false);if(fresh!=null)m.container=fresh;
                }
                seekDetail(m);
            });
        }

        private void alignDetail(DetailMotion m){
            if(detailMotion!=m || !active || zone!=Zone.CONTENT || navigationRoot==null)return;
            Target t=stableDetail(m.destination);
            if(t==null){finishDetail(m);return;}
            current=t;draw();
            Target container=detailContainer(t,m.horizontal());
            if(container==null)container=m.container;
            int delta;
            if(m.horizontal()){
                DetailBlock b=blockFor(t);ShelfMemory memory=b==null?null:shelfMemory.get(b.key);
                int left=container!=null?container.rawBounds.left:contentBounds.left;
                if(memory!=null&&memory.anchorOffset!=Integer.MIN_VALUE)left+=memory.anchorOffset;
                delta=DetailGeometry.horizontalDelta(t.rawBounds,left);
            }else{
                // Header controls keep the natural position, unless clipped.
                int gap=libraryTileGap>0?libraryTileGap:dp(10);
                boolean header=t.detailRole==DetailRole.ARTIST||t.detailRole==DetailRole.DESCRIPTION||DetailGeometry.isHeaderAction(t.detailRole);
                DetailBlock block=blockFor(t);
                // All cards in one shelf share the row's bottom alignment,
                // including Featured On and mixed-height promotional artwork.
                if(block!=null&&block.carousel()){
                    Rect shelf=new Rect(t.rawBounds);shelf.top=block.top();shelf.bottom=block.bottom();
                    delta=DetailGeometry.verticalDelta(shelf,artworkViewport,gap,m.sign(),false);
                }else delta=DetailGeometry.verticalDelta(t.rawBounds,artworkViewport,gap,m.sign(),header);
            }
            int axis=m.horizontal()?t.rawBounds.left:t.rawBounds.bottom;
            int sign=delta>0?1:-1;
            if(Math.abs(delta)<=2 || m.alignmentAttempts++>=2 || m.oldAxis==axis
                    || !DetailGeometry.sameDirection(m.lastDeltaSign,sign)
                    ||!canDetailScroll(container,m.horizontal(),sign)){finishDetail(m);return;}
            m.lastDeltaSign=sign;m.oldAxis=axis;m.container=container;
            if(container.provider!=null){
                if(!scrollDetailPixels(container,m.horizontal(),delta)){finishDetail(m);return;}
            }else{
                if(detailAnimator!=null)detailAnimator.cancel();
                ValueAnimator anim=ValueAnimator.ofInt(0,delta);detailAnimator=anim;
                anim.setDuration(170L);anim.setInterpolator(new DecelerateInterpolator());
                final int[] previous={0};final Target c=container;
                anim.addUpdateListener(v->{
                    if(detailMotion!=m)return;
                    int offset=(Integer)v.getAnimatedValue(),step=offset-previous[0];
                    if(step!=0)c.view.scrollBy(m.horizontal()?step:0,m.horizontal()?0:step);
                    previous[0]=offset;
                });
                anim.start();
            }
            afterDetailScroll(m,()->alignDetail(m));
        }

        private void afterDetailScroll(DetailMotion m,Runnable next){
            decor.postDelayed(()->{
                if(detailMotion!=m)return;
                if(!active||zone!=Zone.CONTENT||!decor.hasWindowFocus()){cancelDetailMotion();return;}
                refresh(false);
                if(detailMotion==m)next.run();
            },m.container!=null&&m.container.provider!=null?350L:200L);
        }

        private void finishDetail(DetailMotion m){
            if(detailMotion!=m)return;
            Target t=stableDetail(m.destination==null?m.origin:m.destination);
            detailMotion=null;
            if(detailAnimator!=null){detailAnimator.cancel();detailAnimator=null;}
            if(t!=null)current=t;
            draw();Integer next=detailKeys.pollFirst();
            if(next!=null)decor.post(()->{if(active&&zone==Zone.CONTENT)detailNavigation(next);});
        }

        private void cancelDetailMotion(){
            detailMotion=null;detailKeys.clear();
            if(detailAnimator!=null){detailAnimator.cancel();detailAnimator=null;}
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
                cancelDetailMotion();
                if(detailRoot!=null && !detailAwaiting){
                    detailBackRoot=detailRoot;detailBackDeadline=SystemClock.uptimeMillis()+2500L;
                    decor.postInvalidateOnAnimation();
                }
                detailAwaiting=false;detailEntryPending=false;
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
            if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0)updateDetailState();
            if(detailAwaiting || detailEntryPending || pendingReturn!=null){
                if(event.getAction()==KeyEvent.ACTION_DOWN){
                    interceptedKeys.add(key);
                    // While the native page is mounting, never send a key to
                    // the previous card or a partially composed header.
                    cancelVertical();
                    skipConfirm=true;
                }else interceptedKeys.remove(key);
                return true;
            }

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
            if(horizontal&&detailMotion!=null && zone==Zone.CONTENT){
                interceptedKeys.add(key);
                if(event.getRepeatCount()==0&&detailKeys.size()<6)detailKeys.addLast(key);
                return true;
            }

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
                cancelDetailMotion();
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
            if(detailMotion!=null){if(detailKeys.size()<6)detailKeys.addLast(key);return;}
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
                Target previous=findRemembered(Zone.CONTENT,mainReturn.get(section));
                if(previous!=null){select(Zone.CONTENT,previous);return;}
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
            if (zone == Zone.CONTENT && detailNavigation(key))return;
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
                    switchZone(hasSearchHeader() ? Zone.SEARCH_HEADER : Zone.TOP);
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
            List<Target> ordered=navTabs(targets);
            // Append real native actions in their semantic order, regardless
            // of where they were originally drawn or where layout puts them.
            for(Target action:topActions) for(Target t:targets)
                if(t.zone==Zone.TOP && t.sameControl(action)){ordered.add(t);break;}
            for(int i=0;i<ordered.size();i++) if(ordered.get(i).sameControl(current)) {
                int next=i+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
                if(next>=0 && next<ordered.size()) {current=ordered.get(next);draw();}
                return true;
            }
            return true;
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
            if(localSearchHeader!=null) {
                Target best=null;
                for(Target t:targets) if(t.zone==Zone.SEARCH_HEADER && inside(t.view,localSearchHeader)){
                    if(t.view instanceof EditText)return t;
                    if(best==null||t.bounds.width()>best.bounds.width())best=t;
                }
                if(best!=null)return best;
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
            if ("SEARCH".equals(section) && !bubble && hasSearchHeader()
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
            if(hasSearchHeader())switchZone(Zone.SEARCH_HEADER);
            else switchZone(Zone.CONTENT);
        }

        private void switchZone(Zone destination) {
            cancelGridMotion();cancelDetailMotion();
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
            libraryCategories.clear();detailText.clear();
            gridRoot = expandedHeader == null && detailRoot==null ? findGridRoot() : null;
            if(detailRoot!=null)libraryGrid=false;
            navigationRoot=detailRoot;
            if(navigationRoot==null && gridRoot==null && genreList==null && recentList==null
                    && visibleBounds(tabHost)!=null && ("HOME".equals(section)||"NEW".equals(section)
                    ||"RADIO".equals(section)||"LIBRARY".equals(section)||"SEARCH".equals(section)))
                navigationRoot=tabHost;
            if(navigationRoot==tabHost && expandedHeader!=null){
                View body=tabHost.findViewById(SEARCH_BODY);
                if(visibleBounds(body)!=null)navigationRoot=body;
            }
            String newScope=detailRoot!=null?"detail:"+System.identityHashCode(detailRoot):"section:"+section+":"+(expandedHeader==null?"main":"results");
            if(!newScope.equals(navigationScope))cancelDetailMotion();
            navigationScope=newScope;
            collect(decor, true);
            syncTopActions(targets,true);
            classifyZones();
            rememberLibraryGap();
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
            if(navigationRoot!=null&&zone==Zone.CONTENT){
                Target exact=stableDetail(detailMotion!=null
                        ?(detailMotion.destination==null?detailMotion.origin:detailMotion.destination):current);
                if(exact!=null)retained=exact;
                else if(detailMotion!=null)retained=current;
                else if(current!=null&&retained!=null&&!sameDetail(current,retained))retained=null;
                if(retained!=null && (retained.readOnly || detailHeading(retained)))retained=null;
                if(retained==null&&allowDefault&&!detailBlocks.isEmpty()){
                    retained=detailRoot!=null?detailControl(DetailRole.PLAY):null;
                    if(retained==null)retained=shelfSelection(detailBlocks.get(0));
                }
            }
            if(detailAwaiting||detailEntryPending||pendingReturn!=null){current=null;active=false;draw();return false;}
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
            Rect nav = measuredTopNav!=null?measuredTopNav:visibleBounds(topNav), bottom = visibleBounds(player);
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
            if(headerBounds==null)headerBounds=visibleBounds(localSearchHeader);
            if (headerBounds != null) contentBounds.top = Math.max(contentBounds.top, headerBounds.bottom + dp(2));
            List<Target> rawDetail=new ArrayList<>();
            java.util.Iterator<Target> iterator = targets.iterator();
            while (iterator.hasNext()) {
                Target item = iterator.next();
                if (inside(item.view, expandedHeader) || inside(item.view,localSearchHeader) || (genreList != null && inside(item.view,landingHeader)))
                    item.zone = Zone.SEARCH_HEADER;
                else if (isTopBubble(item) || inside(item.view, topNav))
                    item.zone = Zone.TOP;
                else if (bottom != null && inside(item.view, player)
                        && item.bounds.centerY() >= bottom.top) item.zone = Zone.PLAYER;
                else if (inside(item.view, detailRoot) || inside(item.view, tabHost) || inside(item.view, landingHeader)) item.zone = Zone.CONTENT;
                else item.zone = zoneFor(screen, item.bounds, playerBaseline);
                // Tiles beneath the floating mini-player may be partly exposed.
                // Retain their real geometry for the grid selection even if they're
                // not directly focusable within the bounded content area yet.
                if(navigationRoot!=null && item.zone==Zone.CONTENT && inside(item.view,navigationRoot))rawDetail.add(item);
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
            if(detailRoot!=null)buildDetailBlocks(rawDetail);
            else if(navigationRoot!=null)buildMainShelfBlocks(rawDetail);
            else{detailBlocks.clear();detailTargets.clear();}
            if(navigationRoot!=null)targets.removeIf(t->t.zone==Zone.CONTENT&&inside(t.view,navigationRoot)&&detailHeading(t));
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
                if (item.zone != destination || destination==Zone.CONTENT && navigationRoot!=null
                        && inside(item.view,navigationRoot) && detailHeading(item)) continue;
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
                ComposeNodes.collect(view, screen, targets, scrollers, gridRoot != null && inside(view, gridRoot),
                        inside(view,navigationRoot)?detailText:null);
            } else {
                boolean scrollable = view.canScrollVertically(1) || view.canScrollVertically(-1)
                        || view.canScrollHorizontally(1) || view.canScrollHorizontally(-1);
                if (!root && (scrollable || inside(view,navigationRoot)&&nativeHorizontalShelf(view))) scrollers.add(new Target(view, null, 0, bounds, null));
                if (!root && (!scrollable || view == edit) && !(inside(view,navigationRoot)&&nativeHorizontalShelf(view)) && view.isEnabled() && (view.isClickable() || view == edit)
                        && bounds.height() < screen.height() * .83f) {
                    Target item = new Target(view, null, 0, bounds, null);
                    view.getLocationOnScreen(location);
                    item.rawBounds.set(location[0], location[1],
                            location[0] + view.getWidth(), location[1] + view.getHeight());
                    addTarget(targets, item);
                } else if(inside(view,navigationRoot) && view instanceof android.widget.TextView
                        && !view.isClickable() && view.isEnabled()) {
                    CharSequence label=((android.widget.TextView)view).getText();
                    if(label!=null&&label.length()>0&&label.length()<=120){
                        Target t=new Target(view,null,0,bounds,null);t.label=label;t.readOnly=true;
                        t.heading=view.getId()==0x7f0a0655||view.getId()==0x7f0a0654||view.getId()==0x7f0a0651;
                        t.rawBounds.set(actualBounds(view));detailText.add(t);
                    }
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
            Rect local = new Rect(isGridTile(current) || isRecentRow(current) || navigationRoot!=null&&inside(current.view,navigationRoot)&&zone==Zone.CONTENT ? current.rawBounds : current.bounds);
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
            cancelDetailMotion();detailAwaiting=false;detailEntryPending=false;pendingReturn=null;detailBackRoot=null;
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
        boolean selected, heading, readOnly;
        DetailRole detailRole=DetailRole.UNKNOWN;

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
            if(readOnly)return false;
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

    static final class DetailGeometry {
        static boolean isHeaderAction(DetailRole role){
            return role==DetailRole.PLAY||role==DetailRole.SHUFFLE||role==DetailRole.DOWNLOAD;
        }
        static int adjacentHeader(int index,int size,int direction){return adjacent(index,size,direction);}
        static int primaryHeader(List<DetailRole> roles){
            int play=roles.indexOf(DetailRole.PLAY);
            return play<0?0:play;
        }
        static boolean sameDirection(int previous,int next){return previous==0||previous==next;}
        static int seekDistance(int itemSize,int viewport,int minimum,int attempt){
            int limit=Math.max(minimum,viewport/3);
            int desired=attempt<=1?Math.max(minimum,itemSize+minimum/2):Math.max(itemSize,viewport/4);
            return Math.max(1,Math.min(limit,desired));
        }
        static boolean isCompleteAlbum(String label){
            String value=label.trim().toLowerCase(java.util.Locale.ROOT);
            return value.equals("show complete album")||value.equals("show full album")
                    ||value.equals("view full album")||value.equals("vollständiges album anzeigen");
        }
        static boolean isShelfHeading(String label){
            String value=label.trim().toLowerCase(java.util.Locale.ROOT);
            return value.startsWith("more by ")||value.startsWith("more from ")||value.startsWith("you might also like")
                    ||value.startsWith("featured on")||value.startsWith("featured in")
                    ||value.startsWith("mehr von ")||value.startsWith("das könnte dir")||value.startsWith("das gefällt dir")
                    ||value.startsWith("ähnliche ")||value.startsWith("weitere von ")||value.startsWith("enthalten in")
                    ||value.startsWith("zu hören auf")||value.startsWith("vorgestellt in")||value.startsWith("zu finden auf");
        }
        static int adjacent(int index,int size,int direction){
            int next=index+direction;
            return index>=0&&index<size&&next>=0&&next<size?next:-1;
        }
        static int horizontalDelta(Rect target,int firstLeft){return target.left-firstLeft;}
        static int verticalDelta(Rect target,Rect viewport,int gap,int direction,boolean header){
            int top=viewport.top+gap,bottom=viewport.bottom-gap;
            if(header){
                if(target.bottom>bottom)return target.bottom-bottom;
                if(target.top<top)return target.top-top;
                return 0;
            }
            if(target.height()>bottom-top)return target.top-top;
            // The real scroll range (including the natural start and end)
            // clamps an otherwise exact alignment on either direction.
            return target.bottom-bottom;
        }
    }

    static final class TopGeometry {
        static Zone upDestination(Zone origin,boolean hasSearchHeader){
            return origin==Zone.CONTENT && hasSearchHeader?Zone.SEARCH_HEADER:Zone.TOP;
        }
        static int tabIndex(String name) {
            switch(name) {
                case "HOME":return 1;case "NEW":return 2;case "RADIO":return 3;
                case "LIBRARY":return 4;case "SEARCH":return 5;default:return -1;
            }
        }
        static Rect tabBounds(Rect host,List<Rect> tabs,int padding) {
            if(tabs.isEmpty())return host.width()<host.height()*12?new Rect(host):null;
            Rect box=new Rect(tabs.get(0));
            for(Rect r:tabs)box.set(Math.min(box.left,r.left),Math.min(box.top,r.top),Math.max(box.right,r.right),Math.max(box.bottom,r.bottom));
            box.set(Math.max(host.left,box.left-padding),Math.max(host.top,box.top-padding),
                    Math.min(host.right,box.right+padding),Math.min(host.bottom,box.bottom+padding));
            return box;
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
            return semanticAxisValue(view,id,scroll,false);
        }
        private static Object semanticAxisValue(View view, int id, boolean scroll,boolean horizontal) throws ReflectiveOperationException {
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
            return semanticLookup.invoke(null, config, (scroll ? scrollByKey : horizontal?
                    Class.forName("w1.D").getField("u"):verticalKey).get(null));
        }

        static boolean hasAxisScroll(View view,int id,boolean horizontal){
            try{return semanticAxisValue(view,id,false,horizontal)!=null&&semanticAxisValue(view,id,true,horizontal)!=null;}
            catch(ReflectiveOperationException|RuntimeException ex){return false;}
        }

        static boolean canAxisScroll(View view,int id,boolean horizontal,int direction){
            try {
                Object range=semanticAxisValue(view,id,false,horizontal);if(range==null)return false;
                Class<?> type=Class.forName("w1.n");
                Method invoke=Class.forName("pi.a").getMethod("invoke");
                float value=((Number)invoke.invoke(type.getField("a").get(range))).floatValue();
                float max=((Number)invoke.invoke(type.getField("b").get(range))).floatValue();
                return direction<0?value>0:value<max;
            }catch(ReflectiveOperationException|RuntimeException e){return false;}
        }

        static boolean scrollAxisBy(View view,int id,boolean horizontal,int pixels){
            try {
                if(semanticAxisValue(view,id,false,horizontal)==null)return false;
                Object action=semanticAxisValue(view,id,true,horizontal);
                Object cb=action==null?null:actionField.get(action);
                return cb!=null&&Boolean.TRUE.equals(scrollInvoke.invoke(cb,horizontal?(float)pixels:0f,horizontal?0f:(float)pixels));
            }catch(ReflectiveOperationException|RuntimeException e){return false;}
        }

        static boolean descendsFrom(View view,int ancestor,int child){
            try{
                Object map=visibleNodes.invoke(delegate.get(view));
                Object a=geometryNode(view,map,ancestor),b=geometryNode(view,map,child);
                if(a==null||b==null)return false;
                Object root=layoutField.get(a),node=layoutField.get(b);
                Method parent=Class.forName("o1.C").getMethod("H");
                for(int i=0;i<45&&node!=null;i++,node=parent.invoke(node))if(node==root)return true;
            }catch(ReflectiveOperationException|RuntimeException e){}
            return false;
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
                    if(up==null || layoutClass.getField("a").getBoolean(up))break;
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
            collect(view,screen,targets,scrollers,grid,null);
        }

        static void collect(View view, Rect screen, List<Target> targets, List<Target> scrollers, boolean grid,List<Target> detailText) {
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
                        item.heading=node.isHeading();
                        if(detailText!=null){
                            try{Rect complete=fullBounds(view,map,id);if(complete!=null)item.rawBounds.set(complete);}
                            catch(ReflectiveOperationException|RuntimeException ignored){}
                        }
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
                        }else if(detailText!=null && id!=-1 && item.label!=null
                                &&item.label.length()>0&&item.label.length()<=120
                                &&!node.isScrollable()){
                            item.readOnly=true;detailText.add(item);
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

