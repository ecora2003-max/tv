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
        expect(280, TvControls.GridGeometry.alignmentDelta(screen, nextSame));
        expect(-278, TvControls.GridGeometry.alignmentDelta(screen, prevSame));
        expect(0, TvControls.GridGeometry.alignmentDelta(screen, origin));
        if (!TvControls.GridGeometry.isTile(screen, origin)) throw new AssertionError("genre tile rejected");
        if (TvControls.GridGeometry.isTile(screen, new Rect(56, 120, 1860, 190))) throw new AssertionError("category row accepted");
        if (!TvControls.GridGeometry.isTile(screen, new Rect(56, 540, 466, 950))) throw new AssertionError("album tile rejected");
        expect(280, TvControls.GridGeometry.alignmentDelta(new Rect(0, 50, 1920, 1130), new Rect(520, 870, 930, 1125)));
        System.out.println("Grid row choice, column retention, and midline alignment checks passed");
    }
}
