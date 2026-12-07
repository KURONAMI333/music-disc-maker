package com.kuronami.musicdiscmaker.lavaplayer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;

/**
 * 取得のたびに新規生成していた {@code CloseableHttpClient} を 1 本に寄せた共有プール。
 *
 * <p>都度構築だと keep-alive が一切効かず、同一解決の中の連続取得でも毎回 TLS ハンドシェイクと
 * 接続確立を払う。ここでは {@link PoolingHttpClientConnectionManager} 付きの共有インスタンスを
 * 1 本だけ持ち、timeout は呼び出し元の per-request {@link RequestConfig} で指定する。
 *
 * <p>リダイレクトは既定で追わない。追うかどうかは呼び出し側の勝手にせず、必要なら
 * 呼び出し側が {@code Location} を検証して手動で追従する ({@link PageMeta#fetchPage})。
 * 共有 client 自体は閉じない。呼び出し側が閉じるのは {@code CloseableHttpResponse} だけ。
 */
final class SharedHttp {

    /** プールの上限。解決スレッドは 2 本だけなので、小さく抑えても並行取得は捌ける。 */
    private static final int MAX_TOTAL_CONNECTIONS = 16;
    /** 同一ホストへの同時接続の上限。 */
    private static final int MAX_PER_ROUTE = 6;
    private static final int READ_BUFFER_BYTES = 8 * 1024;

    private static final CloseableHttpClient CLIENT = create();

    private SharedHttp() {
    }

    private static CloseableHttpClient create() {
        final PoolingHttpClientConnectionManager connections =
                new PoolingHttpClientConnectionManager();
        connections.setMaxTotal(MAX_TOTAL_CONNECTIONS);
        connections.setDefaultMaxPerRoute(MAX_PER_ROUTE);
        return HttpClients.custom()
                .setConnectionManager(connections)
                .setConnectionTimeToLive(60, TimeUnit.SECONDS)
                .disableRedirectHandling()
                .build();
    }

    /** 共有 client。<b>閉じないこと</b>。応答だけを try-with-resources で閉じる。 */
    static CloseableHttpClient client() {
        return CLIENT;
    }

    /** connect / socket / 接続待ちに同じ上限を置いた per-request 設定。 */
    static RequestConfig requestConfig(int timeoutMs) {
        return RequestConfig.custom()
                .setConnectTimeout(timeoutMs)
                .setSocketTimeout(timeoutMs)
                .setConnectionRequestTimeout(timeoutMs)
                .build();
    }

    /**
     * 応答本文を {@code limitBytes} で打ち切って読む。
     *
     * <p>socket timeout は「無通信の間隔」の上限であり総時間の締切ではないため、
     * {@code deadlineMs} を過ぎたら途中でも失敗にする (低速垂れ流しで解決スレッドを
     * 拘束しないため)。
     *
     * @param in          応答本文 (呼び出し側が閉じる)
     * @param limitBytes  読む上限。これを超えた分は読まずに戻る
     * @param deadlineMs  壁時計の締切 (ms)。これを過ぎたら {@link IOException}
     * @return 読んだバイト列 ({@code limitBytes} 以下)
     */
    static byte[] readLimited(InputStream in, int limitBytes, long deadlineMs) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limitBytes, READ_BUFFER_BYTES));
        final byte[] buffer = new byte[READ_BUFFER_BYTES];
        int remaining = limitBytes;
        while (remaining > 0) {
            if (System.currentTimeMillis() > deadlineMs) {
                throw new IOException("timed out reading the response body");
            }
            final int read = in.read(buffer, 0, Math.min(buffer.length, remaining));
            if (read < 0) {
                break;
            }
            if (read == 0) {
                continue;
            }
            out.write(buffer, 0, read);
            remaining -= read;
        }
        return out.toByteArray();
    }

    /** {@link #readLimited(InputStream, int, long)} の UTF-8 版。 */
    static String readLimitedUtf8(InputStream in, int limitBytes, long deadlineMs) throws IOException {
        return new String(readLimited(in, limitBytes, deadlineMs), StandardCharsets.UTF_8);
    }
}
