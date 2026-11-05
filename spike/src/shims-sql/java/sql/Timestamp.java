package java.sql;

public class Timestamp extends java.util.Date {
    private int nanos;
    public Timestamp(long time) { super(time); nanos = (int) (time % 1000) * 1_000_000; }
    public int getNanos() { return nanos; }
    public void setNanos(int n) { nanos = n; }
}
