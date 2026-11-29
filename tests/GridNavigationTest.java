package tv.local.applemusic;
import android.graphics.Rect;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class GridNavigationTest {
    private static void expect(int expected, int got) {
        if (expected != got) throw new AssertionError("expected " + expected + ", got " + got);
    }
    public static void main(String[] args) {
        Rect screen = new Rect(0, 0, 1920, 1080);
        Rect origin = new Rect(520, 540, 930, 795);
        Rect nextLeft = new Rect(56, 816, 466, 1071);
        Rect nextSame = new Rect(520, 820, 930, 1075);
        Rect nextRight = new Rect(984, 818, 1394, 1073);
        Rect laterSame = new Rect(520, 1096, 930, 1351);
        Rect sameRow = new Rect(984, 544, 1394, 799);
        Rect prevSame = new Rect(520, 262, 930, 517);
        List<Rect> candidates = Arrays.asList(nextLeft, laterSame, nextSame, sameRow, prevSame, nextRight);
        expect(2, TvControls.GridGeometry.nextRow(origin, candidates, true, 20));
        expect(4, TvControls.GridGeometry.nextRow(origin, candidates, false, 20));
        expect(-1, TvControls.GridGeometry.nextRow(origin, Collections.singletonList(sameRow), true, 20));
        // Asymmetric bars shift the actual center away from the screen midpoint.
        Rect viewport = new Rect(0, 150, 1920, 920); // center y=535
        expect(412, TvControls.GridGeometry.alignmentDelta(viewport, nextSame));
        expect(-146, TvControls.GridGeometry.alignmentDelta(viewport, prevSame));
        expect(0, TvControls.GridGeometry.alignmentDelta(viewport, new Rect(520, 330, 930, 740)));
        // Square album art plus two caption rows: use only the square, not card center.
        Rect albumCard = new Rect(520, 330, 930, 815);
        Rect albumArt = TvControls.GridGeometry.artworkFallback(albumCard, true);
        expect(740, albumArt.bottom);
        expect(0, TvControls.GridGeometry.alignmentDelta(viewport, albumArt));
        if (!TvControls.GridGeometry.artworkChild(albumCard, albumArt)) throw new AssertionError("real artwork child rejected");
        if (TvControls.GridGeometry.artworkChild(albumCard, new Rect(520, 745, 930, 815))) throw new AssertionError("caption accepted as artwork");
        Rect genreArt = TvControls.GridGeometry.artworkFallback(origin, false);
        expect(origin.bottom, genreArt.bottom);
        expect(132, TvControls.GridGeometry.alignmentDelta(viewport, genreArt));
        if (!TvControls.GridGeometry.isTile(screen, origin)) throw new AssertionError("genre tile rejected");
        if (TvControls.GridGeometry.isTile(screen, new Rect(56, 120, 1860, 190))) throw new AssertionError("category row accepted");
        if (!TvControls.GridGeometry.isTile(screen, new Rect(56, 540, 466, 950))) throw new AssertionError("album tile rejected");
        // Direct test of image vs. tile position when the viewport origin is offset.
        expect(407, TvControls.GridGeometry.alignmentDelta(new Rect(0, 50, 1920, 1130), new Rect(520, 870, 930, 1125)));
        System.out.println("Grid row choice, artwork center, and asymmetric viewport alignment checks passed");
    }
}
