package tv.local.applemusic;

import android.graphics.Rect;

public class DetailNavigationTest {
    private static void expect(int expected,int actual) {
        if(expected!=actual)throw new AssertionError("Expected "+expected+" but got "+actual);
    }
    public static void main(String[] args){
        Rect viewport=new Rect(0,112,1920,990);
        int gap=24;
        // Exact bottom alignment of the track, measured from the real player.
        expect(94,TvControls.DetailGeometry.verticalDelta(new Rect(52,960,1860,1060),viewport,gap,1,false));
        expect(0,TvControls.DetailGeometry.verticalDelta(new Rect(52,866,1860,966),viewport,gap,1,false));
        expect(-100,TvControls.DetailGeometry.verticalDelta(new Rect(52,766,1860,866),viewport,gap,-1,false));
        // Existing scroll boundaries clamp these deltas at the actual view.
        expect(-566,TvControls.DetailGeometry.verticalDelta(new Rect(52,320,1860,400),viewport,gap,1,false));
        // Artist/description/play retain layout if visible.
        expect(0,TvControls.DetailGeometry.verticalDelta(new Rect(52,220,300,260),viewport,gap,-1,true));
        expect(-46,TvControls.DetailGeometry.verticalDelta(new Rect(52,90,300,130),viewport,gap,-1,true));
        expect(54,TvControls.DetailGeometry.verticalDelta(new Rect(52,960,300,1020),viewport,gap,1,true));
        // Horizontal carousel snaps precisely to its first item slot.
        expect(420,TvControls.DetailGeometry.horizontalDelta(new Rect(472,300,850,670),52));
        expect(-420,TvControls.DetailGeometry.horizontalDelta(new Rect(-368,300,10,670),52));
        // Vertical blocks are traversed once regardless of how many cards in each.
        expect(1,TvControls.DetailGeometry.adjacent(0,8,1));
        expect(0,TvControls.DetailGeometry.adjacent(1,8,-1));
        expect(-1,TvControls.DetailGeometry.adjacent(7,8,1));
        expect(-1,TvControls.DetailGeometry.adjacent(0,8,-1));
        // Optional widgets absent: a shorter actual block list still works.
        expect(2,TvControls.DetailGeometry.adjacent(1,3,1));
        expect(-1,TvControls.DetailGeometry.adjacent(2,3,1));
        System.out.println("Detail focus order boundaries, track gap and carousel first-slot alignment passed");
    }
}
