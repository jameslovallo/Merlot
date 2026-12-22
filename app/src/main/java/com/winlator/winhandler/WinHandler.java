package com.winlator.winhandler;

/**
 * Minimal stand-in for Winlator's Windows-side helper service. Merlot does not run that helper,
 * so window focus and raw mouse helpers are no-ops for now.
 */
public class WinHandler {
    public void bringToFront(String className, long handle) {}

    public void mouseEvent(int flags, int x, int y, int wheelDelta) {}
}
