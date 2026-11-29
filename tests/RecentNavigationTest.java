package tv.local.applemusic;

public final class RecentNavigationTest {
    private static void eq(int expected, int actual) {
        if (expected != actual) throw new AssertionError(expected + " != " + actual);
    }
    public static void main(String[] args) {
        int[] home = {Integer.MIN_VALUE, 50, 130, 210};
        int anchor = 210, height = 80;
        // Header at adapter position 0, 5 media rows.
        eq(50, TvControls.RecentGeometry.targetTop(1, 6, home, anchor, height));
        eq(130, TvControls.RecentGeometry.targetTop(2, 6, home, anchor, height));
        eq(210, TvControls.RecentGeometry.targetTop(3, 6, home, anchor, height));
        eq(210, TvControls.RecentGeometry.targetTop(4, 6, home, anchor, height));
        eq(290, TvControls.RecentGeometry.targetTop(5, 6, home, anchor, height));
        // Up uses the same slot geometry; the first 3 restore initial positions.
        eq(210, TvControls.RecentGeometry.targetTop(4, 6, home, anchor, height));
        eq(130, TvControls.RecentGeometry.targetTop(2, 6, home, anchor, height));
        eq(Integer.MIN_VALUE, TvControls.RecentGeometry.targetTop(0, 6, home, anchor, height));
        eq(Integer.MIN_VALUE, TvControls.RecentGeometry.targetTop(6, 6, home, anchor, height));
        // For a longer list, all non-final rows after the third share the anchor.
        eq(210, TvControls.RecentGeometry.targetTop(7, 9, home, anchor, height));
        eq(290, TvControls.RecentGeometry.targetTop(8, 9, home, anchor, height));
        // If player occludes the last title, reserve space on the prior move.
        eq(200, TvControls.RecentGeometry.fitEnd(210,4,6,80,80,360));
        eq(280, TvControls.RecentGeometry.fitEnd(290,5,6,80,80,360));
        eq(210, TvControls.RecentGeometry.fitEnd(210,4,6,80,80,400));
        eq(290, TvControls.RecentGeometry.fitEnd(290,5,6,80,80,400));
        System.out.println("Recent history slot, final row, and player clearance checks passed");
    }
}
