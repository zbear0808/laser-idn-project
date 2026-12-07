package fcj;

import clojure.lang.*;
import java.util.Arrays;

/** Scratch only: 5 doubles at off in a shared double[], as a vector. */
public final class FlatPoint extends APersistentVector implements IObj {
    public final double[] a;
    public final int off;
    final IPersistentMap meta;

    public FlatPoint(double[] a, int off) { this(a, off, null); }
    public FlatPoint(double[] a, int off, IPersistentMap meta) { this.a = a; this.off = off; this.meta = meta; }

    public static FlatPoint of(double x, double y, double r, double g, double b) {
        return new FlatPoint(new double[]{x, y, r, g, b}, 0);
    }

    public double getd(int k) {
        if (k < 0 || k >= 5) throw new IndexOutOfBoundsException();
        return a[off + k];
    }
    public Object nth(int k) { return getd(k); }
    public int count() { return 5; }
    public IPersistentVector cons(Object o) { return LazilyPersistentVector.create(this).cons(o); }
    public IPersistentVector assocN(int i, Object v) {
        if (i >= 0 && i < 5 && v instanceof Double) {
            double[] c = Arrays.copyOfRange(a, off, off + 5);
            c[i] = (Double) v;
            return new FlatPoint(c, 0, meta);
        }
        return LazilyPersistentVector.create(this).assocN(i, v);
    }
    public IPersistentCollection empty() { return (IPersistentCollection) PersistentVector.EMPTY.withMeta(meta); }
    public IPersistentStack pop() { return LazilyPersistentVector.create(this).pop(); }
    public IPersistentMap meta() { return meta; }
    public FlatPoint withMeta(IPersistentMap m) { return new FlatPoint(a, off, m); }
}
