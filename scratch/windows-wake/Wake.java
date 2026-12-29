import java.lang.foreign.*; import java.lang.invoke.*; import java.util.*; import java.util.concurrent.*; import java.util.concurrent.locks.LockSupport;
import static java.lang.foreign.ValueLayout.*;
/** How late do paced sender threads finish on this OS? Modes: run <arm> <secs> <lasers> | burst <secs> <threads>.
 *  Each laser: every 16.7 ms wait as timing/park-until does (parks of at most 5 ms), then 0.35 ms of CPU. Late = finish - due. */
public class Wake {
  static final boolean WIN = System.getProperty("os.name").startsWith("Windows");
  static MethodHandle fn(String lib, String name, FunctionDescriptor d) { Linker l = Linker.nativeLinker();
    return l.downcallHandle(SymbolLookup.libraryLookup(lib, Arena.global()).find(name).get(), d); }
  static void spin(long cpuNs) { long t = System.nanoTime() + cpuNs; while (System.nanoTime() < t) Thread.onSpinWait(); }
  static void power(int control, int state) throws Throwable {
    MemorySegment me = (MemorySegment) fn("kernel32", "GetCurrentProcess", FunctionDescriptor.of(ADDRESS)).invokeExact();
    MemorySegment s = Arena.global().allocate(12); s.set(JAVA_INT, 0, 1); s.set(JAVA_INT, 4, control); s.set(JAVA_INT, 8, state);
    int ok = (int) fn("kernel32", "SetProcessInformation", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT)).invokeExact(me, 4, s, 12);
    System.out.println("  SetProcessInformation(control " + control + ", state " + state + ") = " + ok); }
  static void highClass() throws Throwable {
    MemorySegment me = (MemorySegment) fn("kernel32", "GetCurrentProcess", FunctionDescriptor.of(ADDRESS)).invokeExact();
    int ok = (int) fn("kernel32", "SetPriorityClass", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)).invokeExact(me, 0x80); System.out.println("  HIGH_PRIORITY_CLASS = " + ok); }
  static double q(long[] a, double p) { return a[(int) Math.min(a.length - 1, Math.floor(a.length * p))] / 1e6; }
  public static void main(String[] v) throws Throwable {
    if (v[0].equals("burst")) { int n = Integer.parseInt(v[2]); long end = System.nanoTime() + Long.parseLong(v[1]) * 1_000_000_000L; Random r = new Random(1);
      while (System.nanoTime() < end) { Thread.sleep(2000 + r.nextInt(2000)); Thread[] t = new Thread[n];
        System.out.println(System.currentTimeMillis()); for (int i = 0; i < n; i++) { t[i] = new Thread(() -> spin(200_000_000L)); t[i].start(); } for (Thread x : t) x.join(); } return; }
    String arm = v[1]; int secs = Integer.parseInt(v[2]), n = Integer.parseInt(v[3]);
    if (WIN && !arm.startsWith("default")) { int r = (int) fn("winmm", "timeBeginPeriod", FunctionDescriptor.of(JAVA_INT, JAVA_INT)).invokeExact(1); System.out.println("  timeBeginPeriod(1) = " + r); }
    if (WIN && arm.contains("hidden")) power(5, 5);
    if (WIN && arm.contains("keep")) power(5, 0);
    if (WIN && arm.contains("class")) highClass();
    int pri = arm.contains("prio") ? Thread.MAX_PRIORITY : Thread.NORM_PRIORITY; long gap = 16_666_667L;
    long t0 = System.nanoTime() + 3_000_000_000L, end = t0 + secs * 1_000_000_000L; ConcurrentLinkedQueue<long[]> all = new ConcurrentLinkedQueue<>(); Thread[] ts = new Thread[n];
    for (int i = 0; i < n; i++) { final int k = i; ts[i] = new Thread(() -> { long[] a = new long[2 * secs * 61]; int c = 0; long due = System.nanoTime() + k * gap / n;
        while (due < end) { long w; while ((w = due - System.nanoTime()) > 0) LockSupport.parkNanos(Math.min(w, 5_000_000L)); long woke = System.nanoTime(); if (n > 1) spin(350_000L); long f = System.nanoTime();
          if (due >= t0 && c + 1 < a.length) { a[c++] = f - due; a[c++] = woke - due; } due = Math.max(due + gap, f - gap); }
        all.add(Arrays.copyOf(a, c)); }); ts[i].setPriority(pri); ts[i].start(); }
    for (Thread x : ts) x.join();
    int m = all.stream().mapToInt(a -> a.length / 2).sum(); long[] fin = new long[m], wake = new long[m]; int c = 0; for (long[] a : all) for (int i = 0; i < a.length; i += 2) { fin[c] = a[i]; wake[c++] = a[i + 1]; }
    Arrays.sort(fin); Arrays.sort(wake); int g = 0; for (long x : fin) if (x > 17_000_000L) g++;
    System.out.printf("%-22s lasers %3d | wake late ms p50 %.2f p99 %.2f p99.9 %.2f max %.1f | finish late ms p50 %.2f p99 %.2f p99.9 %.2f max %.1f | over 17 ms %d of %d%n", arm, n, q(wake,.5), q(wake,.99), q(wake,.999), q(wake,1), q(fin,.5), q(fin,.99), q(fin,.999), q(fin,1), g, m); }
}
