package jdk.jfr;

/** Web shim: events are never enabled, so `shouldCommit()` guards in callers are always false. */
public abstract class Event {
    protected Event() {}
    public void begin() {}
    public void end() {}
    public void commit() {}
    public boolean isEnabled() { return false; }
    public boolean shouldCommit() { return false; }
    public void set(int index, Object value) {}
}
