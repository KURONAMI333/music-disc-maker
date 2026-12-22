package com.kuronami.musicdiscmaker;

import net.minecraft.util.Mth;

/**
 * 26.4 で {@code Mth.clamp} が消え、Java 21+ の {@code Math.clamp} へ移った差を吸収する。
 * 引数の順序・意味はどちらも (value, min, max)。
 */
public final class MathCompat {

    //? if >=26.4 {
    /*public static int clamp(int value, int min, int max) {
        return Math.clamp(value, min, max);
    }

    public static long clamp(long value, long min, long max) {
        return Math.clamp(value, min, max);
    }

    public static double clamp(double value, double min, double max) {
        return Math.clamp(value, min, max);
    }

    public static float clamp(float value, float min, float max) {
        return Math.clamp(value, min, max);
    }
    *///?} else {
    public static int clamp(int value, int min, int max) {
        return Mth.clamp(value, min, max);
    }

    public static long clamp(long value, long min, long max) {
        //? if >=1.21 {
        return Mth.clamp(value, min, max);
        //?} else {
        /*// 1.20.1 の Mth に long 版は無い (long 引数は float 版へ解決され精度を落とす)
        return Math.max(min, Math.min(max, value));
        *///?}
    }

    public static double clamp(double value, double min, double max) {
        return Mth.clamp(value, min, max);
    }

    public static float clamp(float value, float min, float max) {
        return Mth.clamp(value, min, max);
    }
    //?}

    private MathCompat() {}
}
