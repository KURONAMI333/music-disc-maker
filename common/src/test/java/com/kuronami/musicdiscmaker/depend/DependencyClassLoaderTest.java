package com.kuronami.musicdiscmaker.depend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.file.Files;
import java.nio.file.Path;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * bridge package の先行委譲 (DEP-01) を確認する。URL 側に同名クラスがあっても
 * 共有する package は bridge (mod 側) のコピーが返り、似た名前の package は誤って
 * bridge 扱いにしない。
 */
class DependencyClassLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void bridgePackagesWinOverUrlClassesWithTheSameName() throws Exception {
        // slf4j-api は test runtime にあるため、URL 側に偽物を置いても本物が返るはず。
        final Path classes = compile("org.slf4j", "Logger",
                "package org.slf4j;\npublic interface Logger { String MARKER = \"url-copy\"; }\n");
        try (DependencyClassLoader loader = new DependencyClassLoader()) {
            loader.addURL(classes.toUri().toURL());
            final Class<?> loaded = loader.loadClass("org.slf4j.Logger");
            final Class<?> bridgeCopy = Class.forName("org.slf4j.Logger", true,
                    DependencyClassLoaderTest.class.getClassLoader());
            assertSame(bridgeCopy, loaded, "URL 側の偽物が bridge より先に返った");
        }
    }

    /** 子クラスローダからの 2 引数版 (loadClass(name, resolve)) でも bridge 先行委譲が効くこと。 */
    @Test
    void twoArgumentLoadClassAlsoBridgesFirst() throws Exception {
        final Path classes = compile("org.slf4j", "Logger",
                "package org.slf4j;\npublic interface Logger { String MARKER = \"url-copy\"; }\n");
        try (ExposingLoader loader = new ExposingLoader()) {
            loader.addURL(classes.toUri().toURL());
            final Class<?> bridgeCopy = Class.forName("org.slf4j.Logger", true,
                    DependencyClassLoaderTest.class.getClassLoader());
            assertSame(bridgeCopy, loader.loadNamed("org.slf4j.Logger", false),
                    "loadClass(name, false) が bridge を迂回した");
            assertSame(bridgeCopy, loader.loadNamed("org.slf4j.Logger", true),
                    "loadClass(name, true) が bridge を迂回した");
        }
    }

    /** protected の 2 引数版を外へ出すだけのサブクラス。 */
    private static final class ExposingLoader extends DependencyClassLoader {
        Class<?> loadNamed(String name, boolean resolve) throws ClassNotFoundException {
            return loadClass(name, resolve);
        }
    }

    @Test
    void lookalikePackageNamesAreNotBridged() throws Exception {
        // org.slf4jfoo は org.slf4j ではない。bridge へ渡すと ClassNotFound になるため、
        // URL 側のクラスがそのまま返ること (境界判定が厳密なこと) を見る。
        final Path classes = compile("org.slf4jfoo", "UrlThing",
                "package org.slf4jfoo;\npublic class UrlThing { public static final String MARKER = \"url\"; }\n");
        try (DependencyClassLoader loader = new DependencyClassLoader()) {
            loader.addURL(classes.toUri().toURL());
            final Class<?> loaded = loader.loadClass("org.slf4jfoo.UrlThing");
            assertEquals("org.slf4jfoo.UrlThing", loaded.getName());
            assertSame(loader, loaded.getClassLoader());
        }
    }

    @Test
    void bridgeOnlyClassesAreFoundThroughTheBridge() throws Exception {
        // mod 側 classpath にだけある橋渡し interface は、URL を足さなくても返る。
        try (DependencyClassLoader loader = new DependencyClassLoader()) {
            final Class<?> loaded = loader.loadClass(
                    "com.kuronami.musicdiscmaker.lavaplayer.api.IMusicLoader");
            final Class<?> expected = Class.forName(
                    "com.kuronami.musicdiscmaker.lavaplayer.api.IMusicLoader", true,
                    DependencyClassLoaderTest.class.getClassLoader());
            assertSame(expected, loaded);
        }
    }

    /** 1 ファイルのソースを一時ディレクトリへコンパイルし、classes 出力先を返す。 */
    private Path compile(String packageName, String className, String source) throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(compiler != null, "JDK compiler is required");
        final Path srcDir = tempDir.resolve("src-" + className).resolve(packageName.replace('.', '/'));
        Files.createDirectories(srcDir);
        final Path src = srcDir.resolve(className + ".java");
        Files.writeString(src, source);
        final Path classes = tempDir.resolve("classes-" + className);
        Files.createDirectories(classes);
        final int rc = compiler.run(null, null, null, "-d", classes.toString(), src.toString());
        assertEquals(0, rc, "compiler failed for " + className);
        return classes;
    }
}
