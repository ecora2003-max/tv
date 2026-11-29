package android.graphics;
public final class Rect {
  public int left, top, right, bottom;
  public Rect(Rect other) { this(other.left,other.top,other.right,other.bottom); }
  public Rect(int l, int t, int r, int b) { left=l; top=t; right=r; bottom=b; }
  public void set(int l,int t,int r,int b) { left=l;top=t;right=r;bottom=b; }
  public int width() { return right - left; }
  public int height() { return bottom - top; }
  public int centerX() { return (left + right) / 2; }
  public int centerY() { return (top + bottom) / 2; }
}

