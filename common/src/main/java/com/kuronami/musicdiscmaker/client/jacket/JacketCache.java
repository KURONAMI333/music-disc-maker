package com.kuronami.musicdiscmaker.client.jacket;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.net.ssl.HttpsURLConnection;

import com.kuronami.musicdiscmaker.MusicDiscMaker;
import com.kuronami.musicdiscmaker.network.UrlGuard;
import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
//? if >=26.4 {
/*import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
*///?} else {
import net.minecraft.client.renderer.texture.DynamicTexture;
//?}
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?} else {
/*import net.minecraft.resources.ResourceLocation;
*///?}

/**
 * ジャケット画像の client 側キャッシュ。URL を非同期で DL → ディスクキャッシュ → {@link DynamicTexture}
 * 登録し、{@link Identifier} を返す。すべて fail-soft (失敗しても再生・GUI に影響しない)。
 *
 * <p>スレッド: DL/デコードは専用スレッド、texture 登録だけ render スレッド ({@link Minecraft#execute})。
 * 上限: メモリ内 texture 数と on-disk 合計サイズを制限。https 以外の URL は拒否。
 */
public final class JacketCache {

    /** DL する画像の最大バイト数 (細工された巨大画像で OOM しない)。 */
    private static final int MAX_IMAGE_BYTES = 3_000_000;
    /** デコード後の各辺の最大ピクセル数 (デコード爆弾対策: 圧縮率が高い画像は byte 上限を抜ける)。 */
    private static final int MAX_IMAGE_DIM = 4096;
    /** デコード後の総ピクセル数上限 (4096×4096 ≈ 1677万px ≈ 64MB@RGBA)。 */
    private static final long MAX_IMAGE_PIXELS = 4096L * 4096L;
    /** メモリに保持する texture の上限枚数 (LRU で追い出す)。 */
    private static final int IN_MEMORY_MAX = 48;
    /**
     * texture へ渡す前に長辺をここへ収める。表示枠は 96 GUI 単位で、GUI スケール 4 で 384 物理 px になる。
     * それ以上の解像度は VRAM の無駄なので、GUI スケール 4 までは拡大表示にならない大きさにする。
     */
    static final int MAX_TEXTURE_DIM = 384;
    /** 保持する texture の総ピクセル予算 (48 枚 × 384×384 でも上限を超えない)。 */
    private static final long MAX_TOTAL_PIXELS = 48L * MAX_TEXTURE_DIM * MAX_TEXTURE_DIM;
    /** 失敗した URL を再試行しない時間。一時的な回線障害で恒久的に出なくなるのを防ぐ。 */
    static final long FAILED_TTL_MS = 60_000L;
    /** on-disk キャッシュの合計サイズ上限。 */
    private static final long DISK_CACHE_MAX_BYTES = 32L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 6000;
    /** リダイレクトの追従回数上限 (初回接続を含む総接続試行数)。各ホップで SSRF 再検査する。 */
    private static final int MAX_REDIRECTS = 5;
    private static final String CACHE_DIR = "mdm_jacket_cache";

    // キューは有界にする (無制限だと巨大な生バイト列を持つ要求が滞留し得る)。飽和時は FAILED にせず再試行可能にする。
    private static final ExecutorService POOL = new ThreadPoolExecutor(2, 2, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64), runnable -> {
                final Thread t = new Thread(runnable, "music_disc_maker-jacket");
                t.setDaemon(true);
                return t;
            });

    // 登録済み texture (アクセス順 LRU)。render スレッドからのみ触る。
    private static final LinkedHashMap<String, Jacket> READY =
            new LinkedHashMap<>(16, 0.75F, true);
    // URL → texture の高速参照 (render スレッド専用)。ヒット時はハッシュ計算も URI 解析もしない。
    // READY から追い出されたら同時に除く。
    private static final LinkedHashMap<String, Jacket> READY_BY_URL =
            new LinkedHashMap<>(16, 0.75F, true);
    //? if >=26.4 {
    /*// 26.4 の ExternalTextureProvider.releaseTexture は空実装のため、GPU テクスチャ解放用に保持する。
    private static final java.util.HashMap<String, TextureResources> READY_RESOURCES =
            new java.util.HashMap<>();
    *///?}
    // READY の総ピクセル数 (render スレッド)。
    private static long readyPixels;
    // DL 中の URL ハッシュ (再要求のスパムを防ぐ)。load 完了/失敗で除かれるので同時実行数で有界。
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
    /** 失敗した URL ハッシュ → 失敗時刻 (ms)。FIFO で上限を設け、TTL 経過後は再試行可能にする。 */
    private static final int FAILED_MAX = 512;
    private static final Map<String, Long> FAILED = Collections.synchronizedMap(
            new LinkedHashMap<String, Long>(64, 0.75F, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > FAILED_MAX;
                }
            });

    private JacketCache() {
    }

    /** 準備済みジャケット: texture の場所と元画像サイズ (アスペクト比の維持に使う)。 */
    //? if >=1.21.11 {
    public static final class Jacket {
        private final Identifier texture;
        Jacket(Identifier texture, int width, int height, String hash) {
            this.texture = texture; this.width = width; this.height = height; this.hash = hash;
        }
        Jacket(Identifier texture, int width, int height) { this(texture, width, height, null); }
        public Identifier texture() { return texture; }
    //?} else {
    /*public static final class Jacket {
        private final ResourceLocation texture;
        Jacket(ResourceLocation texture, int width, int height, String hash) {
            this.texture = texture; this.width = width; this.height = height; this.hash = hash;
        }
        Jacket(ResourceLocation texture, int width, int height) { this(texture, width, height, null); }
        public ResourceLocation texture() { return texture; }
    *///?}
        private final int width;
        private final int height;
        /** READY の鍵。URL ヒット時に READY 側の LRU アクセス順だけを更新するために保持する。 */
        final String hash;
        public int width() { return width; }
        public int height() { return height; }
        @Override public boolean equals(Object other) {
            return other instanceof Jacket that && width == that.width && height == that.height
                    && java.util.Objects.equals(texture, that.texture);
        }
        @Override public int hashCode() { return java.util.Objects.hash(texture, width, height); }
        @Override public String toString() {
            return "Jacket[texture=" + texture + ", width=" + width + ", height=" + height + "]";
        }
    }

    /**
     * ジャケット URL に対応するジャケットを返す。まだ無ければ非同期 DL を開始して {@code null} を返す
     * (準備できたら次フレーム以降で non-null になる)。render スレッドから呼ぶこと。
     */
    public static Jacket get(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        // 準備済みならハッシュも URI 解析もせず即返す (ツールチップ表示中は毎フレーム呼ばれる)。
        final Jacket byUrl = READY_BY_URL.get(url);
        if (byUrl != null) {
            // READY 側の LRU アクセス順も更新する (保持している hash で引くので再計算はしない)。
            // これがないと READY_BY_URL 経由の参照が数えられず、よく見る画像から追い出される。
            if (byUrl.hash != null) {
                READY.get(byUrl.hash);
            }
            return byUrl;
        }
        // render スレッド: DNS を伴わない安価な scheme チェックのみ (完全なガードは loadAsync で off-thread)。
        if (!isHttpsScheme(url)) {
            return null;
        }
        final String hash = hash(url);
        final Jacket ready = READY.get(hash); // LRU: get がアクセス順を更新
        if (ready != null) {
            READY_BY_URL.put(url, ready);
            return ready;
        }
        if (isFreshFailure(hash) || !PENDING.add(hash)) {
            return null; // 直近失敗 or DL 中
        }
        try {
            POOL.submit(() -> loadAsync(url, hash));
        } catch (final RejectedExecutionException ex) {
            // キュー飽和: 失敗として記録せず、後で再試行できるようにする。
            PENDING.remove(hash);
        }
        return null;
    }

    /**
     * 画像 URL のガード: scheme を https に限定し、さらに {@link UrlGuard} で内部・予約 IP (SSRF) を遮断する。
     * {@code thumbnailUrl} はサーバ同期のデータコンポーネント = 攻撃者制御値なので必須。
     * DNS 解決を伴うので render スレッドから呼ばない (呼び出しは {@link #loadAsync} / {@link #download} = 専用スレッド)。
     */
    static boolean isAllowedImageUrl(String url) {
        // ジャケット取得は https のみ (UrlGuard は http も許すので scheme をここで絞る)。
        if (!isHttpsScheme(url)) {
            return false;
        }
        // 内部・予約 IP (クラウドメタデータ・LAN・ループバック等) を遮断。
        return UrlGuard.inspect(url) == UrlGuard.Reason.OK;
    }

    /** scheme が https か (DNS を伴わない安価な判定・render スレッド安全)。厳密検証は off-thread 側で行う。 */
    static boolean isHttpsScheme(String url) {
        return url != null && url.length() >= 8 && url.regionMatches(true, 0, "https://", 0, 8);
    }

    private static void loadAsync(String url, String hash) {
        // off-thread: https + SSRF(内部 IP) の完全ガード。DNS 解決を伴うので render スレッドから外してある。
        if (!isAllowedImageUrl(url)) {
            markFailed(hash);
            return;
        }
        try {
            byte[] bytes = readFromDisk(hash);
            if (bytes == null) {
                bytes = download(url);
                if (bytes != null) {
                    writeToDisk(hash, bytes);
                }
            }
            if (bytes == null) {
                markFailed(hash);
                return;
            }
            // デコード前に寸法を検査してデコード爆弾を弾く (byte 上限だけでは展開後サイズを防げない)。
            if (!dimensionsWithinLimit(bytes)) {
                //? if >=1.21.11 {
                MusicDiscMaker.LOGGER.debug("Rejected jacket image (oversized or unknown dimensions): {}", url);
                //?} elif >=1.21 {
                /*MusicDiscMaker.LOGGER.debug("Rejected jacket image (oversized or unknown dimensions): {}", url);
                *///?} else {
                /*MusicDiscMaker.LOGGER.debug("Rejected jacket image (oversized or unknown dimensions): {}", url);
                *///?}
                markFailed(hash);
                return;
            }
            // NativeImage.read は PNG 署名を必須とする (PngInfo.validateHeader) = PNG 専用。
            // YouTube サムネ等の JPEG は ImageIO で decode → PNG に再エンコードしてから渡す。
            final byte[] pngBytes = toPngBytes(bytes);
            final NativeImage image;
            try (InputStream in = new ByteArrayInputStream(pngBytes)) {
                image = NativeImage.read(in);
            }
            // texture 登録は render スレッドで行う (off-thread 登録は OpenGL 破壊のバグ源)。
            Minecraft.getInstance().execute(() -> register(hash, image, url));
        } catch (final Throwable t) {
            //? if >=1.21.11 {
            MusicDiscMaker.LOGGER.debug("Failed to fetch jacket image ({}): {}", url, t.toString());
            //?} elif >=1.21 {
            /*MusicDiscMaker.LOGGER.debug("Failed to fetch jacket image ({})", url, t);
            *///?} else {
            /*MusicDiscMaker.LOGGER.debug("Failed to fetch jacket image ({}): {}", url, t.toString());
            *///?}
            markFailed(hash);
        }
    }

    private static void register(String hash, NativeImage image, String url) {
        boolean imageClosed = false;
        try {
            final int w = image.getWidth();
            final int h = image.getHeight();
            //? if >=1.21.11 {
            final Identifier rl = Identifier.fromNamespaceAndPath(
            //?} elif >=1.21 {
            /*final ResourceLocation rl = ResourceLocation.fromNamespaceAndPath(
            *///?} else {
            /*final ResourceLocation rl = new ResourceLocation(
            *///?}
                    MusicDiscMaker.MODID, "jacket/" + hash);
            //? if >=26.4 {
            /*// 26.4 は TextureManager が provider 登録になり、外部で作った画像は ExternalTextureProvider で渡す。
            // from2dImage が GPU 転送を完了するので元 NativeImage は即閉じ、GPU 側は eviction 時に自前で close する。
            final TextureResources resources;
            try {
                resources = TextureResources.from2dImage(() -> "mdm_jacket/" + hash, image);
            } finally {
                image.close();
                imageClosed = true;
            }
            try {
                Minecraft.getInstance().getTextureManager()
                        .registerProvider(rl, new ExternalTextureProvider(resources));
            } catch (final Throwable t) {
                resources.close();
                throw t;
            }
            final TextureResources prev = READY_RESOURCES.put(hash, resources);
            if (prev != null) {
                prev.close();
            }
            *///?} elif >=1.21.11 {
            // 26.1.2 の DynamicTexture は Supplier<String> ラベルを要求する (1.21.1 の NativeImage 単独形とは別)。
            Minecraft.getInstance().getTextureManager()
                    .register(rl, new DynamicTexture(() -> "mdm_jacket/" + hash, image));
            //?} else {
            /*Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(image));
            *///?}
            final Jacket jacket = new Jacket(rl, w, h, hash);
            READY.put(hash, jacket);
            READY_BY_URL.put(url, jacket);
            readyPixels += (long) w * h;
            evictIfNeeded();
        } catch (final Throwable t) {
            if (!imageClosed) {
                image.close();
            }
            markFailed(hash);
        } finally {
            PENDING.remove(hash);
        }
    }

    /** LRU: 枚数上限・総ピクセル予算を超えたら最古の texture を解放する (render スレッド)。 */
    private static void evictIfNeeded() {
        // 最後の 1 枚は予算超過でも残す。単体で予算を超える画像 (ImageIO フォールバックの PNG 等) を
        // 登録直後に自身で追い出すと、毎フレーム再ロードの無限ループになる。
        while (READY.size() > 1 && (READY.size() > IN_MEMORY_MAX || readyPixels > MAX_TOTAL_PIXELS)) {
            final var it = READY.entrySet().iterator();
            if (!it.hasNext()) {
                break;
            }
            final var entry = it.next();
            final String evictedHash = entry.getKey();
            final Jacket evicted = entry.getValue();
            //? if >=1.21.11 {
            final Identifier oldest = evicted.texture();
            //?} else {
            /*final ResourceLocation oldest = evicted.texture();
            *///?}
            it.remove();
            readyPixels -= (long) evicted.width() * evicted.height();
            READY_BY_URL.values().removeIf(jacket -> jacket == evicted);
            try {
                Minecraft.getInstance().getTextureManager().release(oldest);
            } catch (final Throwable ignored) {
                // release 失敗は無視 (次回起動で GC される)
            }
            //? if >=26.4 {
            /*final TextureResources evictedRes = READY_RESOURCES.remove(evictedHash);
            if (evictedRes != null) {
                try {
                    evictedRes.close();
                } catch (final Throwable ignored) {
                    // close 失敗は無視
                }
            }
            *///?}
        }
    }

    private static void markFailed(String hash) {
        FAILED.put(hash, System.currentTimeMillis());
        PENDING.remove(hash);
    }

    /** 直近 {@link #FAILED_TTL_MS} 以内の失敗か。期限切れの記録は落として再試行可能にする。 */
    private static boolean isFreshFailure(String hash) {
        synchronized (FAILED) {
            final Long failedAt = FAILED.get(hash);
            if (failedAt == null) {
                return false;
            }
            if (isFreshFailure(failedAt, System.currentTimeMillis())) {
                return true;
            }
            FAILED.remove(hash);
            return false;
        }
    }

    /** 失敗時刻から {@link #FAILED_TTL_MS} 未満か (境界含まず)。 */
    static boolean isFreshFailure(long failedAtMs, long nowMs) {
        return nowMs - failedAtMs < FAILED_TTL_MS;
    }

    /** PNG 署名 (89 50 4E 47 0D 0A 1A 0A)。 */
    private static boolean isPng(byte[] b) {
        return b.length >= 8
                && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && (b[4] & 0xFF) == 0x0D && (b[5] & 0xFF) == 0x0A
                && (b[6] & 0xFF) == 0x1A && (b[7] & 0xFF) == 0x0A;
    }

    /**
     * {@link NativeImage#read} は PNG 署名を必須とする ({@code PngInfo.validateHeader}) ため PNG 専用。
     * {@link ImageIO} で decode し、端の単色の帯を切って ({@link JacketBars}) PNG に再エンコードして返す。
     * 帯が無い PNG はそのまま返す。寸法は呼び出し前に {@link #dimensionsWithinLimit} で検査済み。
     */
    private static byte[] toPngBytes(byte[] bytes) throws IOException {
        final java.awt.image.BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(bytes));
        if (decoded == null && isPng(bytes)) {
            return bytes;
        }
        final java.awt.image.BufferedImage img = decoded == null ? null
                : downscaleToFit(JacketBars.trim(decoded));
        if (img == decoded && isPng(bytes)) {
            return bytes;
        }
        if (img == null) {
            //? if >=1.21.11 {
            throw new IOException("ImageIO could not decode the image");
            //?} elif >=1.21 {
            /*throw new IOException("ImageIO could not decode the image");
            *///?} else {
            /*throw new IOException("ImageIO could not decode the image");
            *///?}
        }
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        if (!ImageIO.write(img, "png", out)) {
            //? if >=1.21.11 {
            throw new IOException("Failed to re-encode the image as PNG (no writer available)");
            //?} elif >=1.21 {
            /*throw new IOException("Failed to re-encode the image as PNG (no writer available)");
            *///?} else {
            /*throw new IOException("Failed to re-encode the image as PNG (no writer available)");
            *///?}
        }
        return out.toByteArray();
    }

    /**
     * 長辺が {@link #MAX_TEXTURE_DIM} を超える画像を、アスペクト比を保って縮小する。収まる画像はそのまま返す。
     * 1 回のバイリニアで大きく縮めると間引きになって粗くなるため、半分ずつ縮めてから最後に目標寸法へ合わせる。
     */
    static BufferedImage downscaleToFit(BufferedImage img) {
        final int w = img.getWidth();
        final int h = img.getHeight();
        final int longest = Math.max(w, h);
        if (longest <= MAX_TEXTURE_DIM) {
            return img;
        }
        final double scale = (double) MAX_TEXTURE_DIM / longest;
        final int nw = Math.max(1, (int) Math.round(w * scale));
        final int nh = Math.max(1, (int) Math.round(h * scale));
        BufferedImage cur = img;
        int cw = w;
        int ch = h;
        while (cw / 2 >= nw && ch / 2 >= nh) {
            cw /= 2;
            ch /= 2;
            cur = resample(cur, cw, ch);
        }
        return cw == nw && ch == nh ? cur : resample(cur, nw, nh);
    }

    private static BufferedImage resample(BufferedImage src, int nw, int nh) {
        final BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /**
     * デコード前に画像ヘッダから寸法を読み、上限超えを弾く (デコード爆弾対策)。ヘッダだけを読むので
     * ピクセルは展開しない。寸法を読めない/対応外フォーマットの画像は安全側で拒否する。
     */
    private static boolean dimensionsWithinLimit(byte[] bytes) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (iis == null) {
                return false;
            }
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return false; // 対応外フォーマット
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                final int w = reader.getWidth(0);
                final int h = reader.getHeight(0);
                return w > 0 && h > 0 && w <= MAX_IMAGE_DIM && h <= MAX_IMAGE_DIM
                        && (long) w * h <= MAX_IMAGE_PIXELS;
            } finally {
                reader.dispose();
            }
        } catch (final Exception ex) {
            return false; // 寸法を読めない画像は拒否
        }
    }

    private static byte[] download(String startUrl) throws IOException {
        String current = startUrl;
        for (int hop = 0; hop < MAX_REDIRECTS; hop++) {
            // リダイレクトを手動追従し、各ホップの解決先 IP を再検査する (redirect による SSRF を塞ぐ)。
            if (!isAllowedImageUrl(current)) {
                return null;
            }
            final URLConnection raw = URI.create(current).toURL().openConnection();
            if (!(raw instanceof HttpsURLConnection conn)) {
                return null; // https 以外は弾く
            }
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false); // 手動で追い、各リダイレクト先を再検査する
            conn.setRequestProperty("User-Agent", "MusicDiscMaker");
            conn.connect();
            final int code = conn.getResponseCode();
            if (code / 100 == 3) {
                final String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isBlank()) {
                    return null;
                }
                current = URI.create(current).resolve(location).toString(); // 相対 Location も解決
                continue;
            }
            if (code / 100 != 2) {
                conn.disconnect();
                return null;
            }
            try (InputStream in = conn.getInputStream()) {
                final byte[] buf = new byte[8192];
                final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_IMAGE_BYTES) {
                        return null; // 上限超過は破棄
                    }
                }
                return out.toByteArray();
            } finally {
                conn.disconnect();
            }
        }
        return null; // リダイレクトが多すぎる
    }

    private static Path cacheDir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve(CACHE_DIR);
    }

    private static byte[] readFromDisk(String hash) {
        try {
            final Path f = cacheDir().resolve(hash + ".png");
            if (Files.isRegularFile(f)) {
                return Files.readAllBytes(f);
            }
        } catch (final IOException ignored) {
            // 読めなければ DL に回す
        }
        return null;
    }

    private static void writeToDisk(String hash, byte[] bytes) {
        try {
            final Path dir = cacheDir();
            Files.createDirectories(dir);
            Files.write(dir.resolve(hash + ".png"), bytes);
            pruneDisk(dir);
        } catch (final IOException ignored) {
            // ディスクに書けなくてもメモリ内では使える
        }
    }

    /** on-disk 合計が上限を超えたら古いファイルから削除する。 */
    private static void pruneDisk(Path dir) throws IOException {
        try (var stream = Files.list(dir)) {
            final List<Path> files = new ArrayList<>(stream.filter(Files::isRegularFile).toList());
            long total = 0;
            for (final Path f : files) {
                total += Files.size(f);
            }
            if (total <= DISK_CACHE_MAX_BYTES) {
                return;
            }
            files.sort(Comparator.comparingLong(p -> lastModified(p)));
            for (final Path f : files) {
                if (total <= DISK_CACHE_MAX_BYTES) {
                    break;
                }
                final long size = safeSize(f);
                if (Files.deleteIfExists(f)) {
                    total -= size;
                }
            }
        }
    }

    private static long lastModified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (final IOException ex) {
            return 0L;
        }
    }

    private static long safeSize(Path p) {
        try {
            return Files.size(p);
        } catch (final IOException ex) {
            return 0L;
        }
    }

    private static String hash(String url) {
        try {
            final MessageDigest md = MessageDigest.getInstance("SHA-1");
            final byte[] digest = md.digest(url.getBytes(StandardCharsets.UTF_8));
            final StringBuilder sb = new StringBuilder(digest.length * 2);
            for (final byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (final Exception ex) {
            // SHA-1 は必ず在るが、念のため衝突しにくいフォールバック。
            return Integer.toHexString(url.hashCode());
        }
    }
}

