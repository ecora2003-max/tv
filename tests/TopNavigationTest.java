package tv.local.applemusic;
import java.util.Arrays;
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
        System.out.println("Active tab and equal bubble gaps verified");
    }
}
