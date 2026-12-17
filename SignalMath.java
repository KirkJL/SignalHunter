package com.signalhunt.locator;
public final class SignalMath {
    private SignalMath() {}
    public static boolean valid(int rssi) { return rssi >= -127 && rssi <= 20; }
    public static double smooth(double old, int next) { return Double.isNaN(old) ? next : old * .65 + next * .35; }
    public static double distance(double rssi, double reference, double exponent) { return Math.pow(10, (reference-rssi)/(10*exponent)); }
    public static String proximity(double rssi) { return rssi >= -40 ? "VERY HOT" : rssi >= -53 ? "HOT" : rssi >= -65 ? "WARM" : rssi >= -78 ? "COOL" : "COLD"; }
    public static boolean fresh(long seen, long now, boolean ble) { return seen > 0 && now >= seen && now-seen < (ble ? 15000 : 45000); }
}
