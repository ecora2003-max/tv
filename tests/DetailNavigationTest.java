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
        // Header is a single vertical block and the primary focus is Play,
        // not Shuffle even though it is the first horizontal button.
        java.util.List<TvControls.DetailRole> controls=java.util.Arrays.asList(
                TvControls.DetailRole.SHUFFLE,TvControls.DetailRole.PLAY,TvControls.DetailRole.DOWNLOAD);
        expect(1,TvControls.DetailGeometry.primaryHeader(controls));
        expect(0,TvControls.DetailGeometry.adjacentHeader(1,3,-1));
        expect(2,TvControls.DetailGeometry.adjacentHeader(1,3,1));
        expect(-1,TvControls.DetailGeometry.adjacentHeader(2,3,1));
        expect(0,TvControls.DetailGeometry.primaryHeader(java.util.Collections.singletonList(TvControls.DetailRole.PLAY)));
        for(String heading:new String[]{"More by Sabrina Carpenter","You Might Also Like","Featured On",
                "Mehr von Sabrina","Enthalten in"}) if(!TvControls.DetailGeometry.isShelfHeading(heading))
            throw new AssertionError("heading not excluded: "+heading);
        if(TvControls.DetailGeometry.isShelfHeading("Show Complete Album")
                ||!TvControls.DetailGeometry.isCompleteAlbum("Vollständiges Album anzeigen"))
            throw new AssertionError("real album link must remain selectable");
        // Seek whole item; do not oscillate when layout snaps or clamps.
        expect(104,TvControls.DetailGeometry.seekDistance(80,870,48,1));
        expect(217,TvControls.DetailGeometry.seekDistance(80,870,48,2));
        expect(290,TvControls.DetailGeometry.seekDistance(400,870,48,1));
        if(TvControls.DetailGeometry.sameDirection(1,-1)||!TvControls.DetailGeometry.sameDirection(0,-1))
            throw new AssertionError("scroll correction reversed");
        System.out.println("Detail/section shelf order, Play entry, captions, track gap and horizontal snapping checks passed");
    }
}
