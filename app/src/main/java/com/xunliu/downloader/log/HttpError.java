package com.xunliu.downloader.log;

/**
 * 带 HTTP 状态码的异常：让「404 没找到仓库」和「网络断了」在日志里能分开。
 *
 * 为什么需要它：以前 404 会被包成一句「没找到仓库或发布」，写进 net 日志时 code 是 0，
 * 看起来和 DNS 失败、超时一模一样，排查时分不清是「这个仓库真的没有」还是「网不行」。
 *
 * 用法：HTTP 层拿到状态码就 throw new HttpError(404, "没找到仓库或发布")，
 * 上层照旧 catch (Exception e) 不受影响；日志层用 {@code e instanceof HttpError} 取真实状态码。
 */
public class HttpError extends Exception {

    /** 真实 HTTP 状态码（200/401/403/404/429/5xx…）；0 表示压根没拿到响应（DNS / 超时 / 断网）。 */
    public final int httpCode;

    public HttpError(int httpCode, String message) {
        super(message);
        this.httpCode = httpCode;
    }
}
