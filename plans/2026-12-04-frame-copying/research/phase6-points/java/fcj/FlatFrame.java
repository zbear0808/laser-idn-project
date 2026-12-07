package fcj;

import clojure.lang.*;

/** Scratch only: a frame as one double[] of 5n, a read-only vector of FlatPoints. */
public final class FlatFrame extends APersistentVector implements IObj, IReduceInit {
    public final double[] a;
    public final int n;
    final IPersistentMap meta;

    public FlatFrame(double[] a, int n) { this(a, n, null); }
    public FlatFrame(double[] a, int n, IPersistentMap meta) { this.a = a; this.n = n; this.meta = meta; }

    public FlatPoint point(int i) {
        if (i < 0 || i >= n) throw new IndexOutOfBoundsException();
        return new FlatPoint(a, 5 * i);
    }
    public double getd(int i, int k) {
        if (i < 0 || i >= n || k < 0 || k >= 5) throw new IndexOutOfBoundsException();
        return a[5 * i + k];
    }
    public Object nth(int i) { return point(i); }
    public int count() { return n; }
    public IPersistentVector cons(Object o) { return LazilyPersistentVector.create(this).cons(o); }
    public IPersistentVector assocN(int i, Object v) { return LazilyPersistentVector.create(this).assocN(i, v); }
    public IPersistentCollection empty() { return PersistentVector.EMPTY; }
    public IPersistentStack pop() { return LazilyPersistentVector.create(this).pop(); }
    public IPersistentMap meta() { return meta; }
    public FlatFrame withMeta(IPersistentMap m) { return new FlatFrame(a, n, m); }
    public Object reduce(IFn f, Object init) {
        for (int i = 0; i < n; i++) {
            init = f.invoke(init, new FlatPoint(a, 5 * i));
            if (RT.isReduced(init)) return ((IDeref) init).deref();
        }
        return init;
    }
}
