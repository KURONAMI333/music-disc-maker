package com.kuronami.musicdiscmaker.depend;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;

/**
 * LavaPlayer 一式を NeoForge の ModLauncher から隔離してロードする classloader。
 *
 * <p>親を {@code null} (bootstrap) にすることで ModLauncher の変換 classloader 階層から
 * 完全に切り離す。LavaPlayer は独自の bytecode 操作・native ローダ・推移依存を持ち、
 * mod classpath に直接載せると衝突するため (この隔離が LavaPlayer fork 作者自身の手法)。
 *
 * <p>ただし以下の package だけは mod classloader へ委譲し、同一クラスを共有する:
 * <ul>
 *   <li>{@code ...lavaplayer.api} — mod と impl が同じ橋渡し interface を見るため</li>
 *   <li>{@code org.slf4j} — ログを mod 側へ集約するため</li>
 *   <li>{@code javax.script} / {@code javax.lang} — youtube source の rhino が使う JDK API</li>
 * </ul>
 */
public class DependencyClassLoader extends URLClassLoader {

    private static final List<String> BRIDGE_PACKAGES = List.of(
            "com.kuronami.musicdiscmaker.lavaplayer.api",
            "org.slf4j",
            "javax.script",
            "javax.lang");

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final ClassLoader bridge;

    public DependencyClassLoader() {
        super(new URL[] {}, null);
        this.bridge = getClass().getClassLoader();
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        // 共有する package は URL 側より先に bridge へ渡す。URL 側を先に引くと、将来
        // 推移依存が bridge 対象 (slf4j-api 等) を巻き込んだ瞬間に別コピーが読み込まれ、
        // 同一性が壊れる。判定は package の境界 (末尾ドット) まで厳密に行う。
        // 1 引数版だけを上書きすると子からの loadClass(name, false) がこの委譲を迂回するため2引数版に置く。
        for (final String pkg : BRIDGE_PACKAGES) {
            if (name.equals(pkg) || name.startsWith(pkg + ".")) {
                final Class<?> loaded = bridge.loadClass(name);
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
        return super.loadClass(name, resolve);
    }

    @Override
    public void addURL(URL url) {
        super.addURL(url);
    }
}

