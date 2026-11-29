package tv.local.applemusic;
import java.util.Arrays;
import android.graphics.Rect;
public class TopNavigationTest {
    private static void expect(int[] wanted, int[] actual) {
        if(!Arrays.equals(wanted,actual)) throw new AssertionError(Arrays.toString(actual));
    }
    public static void main(String[] args) {
        String[] tabs={"HOME","NEW","RADIO","LIBRARY","SEARCH"};
        for(int i=0;i<tabs.length;i++) if(TvControls.TopGeometry.tabIndex(tabs[i])!=i+1) throw new AssertionError(tabs[i]);
        if(TvControls.TopGeometry.tabIndex("")!=-1)throw new AssertionError("unknown");
        expect(new int[]{1210,1270},TvControls.TopGeometry.bubbleLefts(1200,1500,10,new int[]{50,50}));
        expect(new int[]{1210},TvControls.TopGeometry.bubbleLefts(1200,1500,10,new int[]{50}));
        expect(new int[]{1205,1260},TvControls.TopGeometry.bubbleLefts(1200,1310,10,new int[]{50,50}));
        Rect full=new Rect(0,0,1920,100);
        Rect visible=TvControls.TopGeometry.tabBounds(full,Arrays.asList(new Rect(460,12,550,88),
                new Rect(550,12,700,88),new Rect(1200,12,1300,88)),8);
        expect(new int[]{452,4,1308,96},new int[]{visible.left,visible.top,visible.right,visible.bottom});
        expect(new int[]{1328,1428},TvControls.TopGeometry.bubbleLefts(visible.right,1900,20,new int[]{80,80}));
        if(TvControls.TopGeometry.tabBounds(full,java.util.Collections.emptyList(),8)!=null)
            throw new AssertionError("full-width Compose wrapper is not the nav");
        System.out.println("Active tab, visible nav hitboxes and equal bubble gaps verified");
    }
}
