package com.cinema.booking.support;

import com.cinema.booking.payment.CreatedPayment;
import com.cinema.booking.payment.GatewayPayment;
import com.cinema.booking.payment.PaymentGateway;
import com.cinema.booking.payment.PaymentRequest;
import com.cinema.common.web.ApiException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpStatus;

public class FakePaymentGateway implements PaymentGateway {

    private final AtomicInteger createCalls = new AtomicInteger();
    private final Map<String, String> statuses = new ConcurrentHashMap<>();
    private final Map<String, Long> amounts = new ConcurrentHashMap<>();
    private final List<String> refunds = new CopyOnWriteArrayList<>();
    private final List<PaymentRequest> requests = new CopyOnWriteArrayList<>();
    private volatile boolean failNext;
    private volatile String failRefundOnce;
    private volatile boolean failCancelOnce;
    private final List<String> cancels = new CopyOnWriteArrayList<>();
    private volatile boolean loseRefundResponseOnce;
    private volatile boolean down;
    private volatile String rejected;
    private volatile Runnable duringRefund;
    private final List<String> refundCalls = new CopyOnWriteArrayList<>();
    private volatile java.util.concurrent.CountDownLatch createEntered;
    private volatile java.util.concurrent.CountDownLatch createRelease;

    public void reset() {
        createCalls.set(0);
        statuses.clear();
        amounts.clear();
        refunds.clear();
        requests.clear();
        failNext = false;
        failRefundOnce = null;
        failCancelOnce = false;
        cancels.clear();
        loseRefundResponseOnce = false;
        down = false;
        rejected = null;
        duringRefund = null;
        refundCalls.clear();
        createEntered = null;
        createRelease = null;
    }

    /** Lần tạo thanh toán kế tiếp báo {@code entered} rồi chờ {@code release}. */
    public void blockNextCreate(java.util.concurrent.CountDownLatch entered, java.util.concurrent.CountDownLatch release) {
        createRelease = release;
        createEntered = entered;
    }

    /** Cổng hoàn tiền xong nhưng phản hồi bị mất (timeout). */
    public void loseRefundResponseOnce() {
        loseRefundResponseOnce = true;
    }

    /** Cổng chết hẳn: hoàn tiền và hỏi trạng thái đều lỗi. */
    public void down(boolean down) {
        this.down = down;
    }

    /** Cổng từ chối hoàn riêng giao dịch này, lần nào cũng vậy. */
    public void alwaysRejectRefund(String paymentId) {
        rejected = paymentId;
    }

    /** Chạy {@code action} một lần, đúng lúc cổng đang xử lý lệnh hoàn kế tiếp. */
    public void duringNextRefund(Runnable action) {
        duringRefund = action;
    }

    /** Mọi lời gọi hoàn tiền, kể cả lỗi; {@link #refunds} chỉ ghi lần tiền thật sự đi. */
    public List<String> refundCalls() {
        return refundCalls;
    }

    public void setPayment(String paymentId, String status, long amount) {
        statuses.put(paymentId, status);
        amounts.put(paymentId, amount);
    }

    public void failNext() {
        failNext = true;
    }

    /** Lần hoàn kế tiếp của riêng giao dịch này lỗi: job quét cả đơn nợ tiền mà lớp test khác để lại, thứ tự ngẫu nhiên. */
    public void failRefundOnce(String paymentId) {
        failRefundOnce = paymentId;
    }

    public void failCancelOnce() {
        failCancelOnce = true;
    }

    public List<String> cancels() {
        return cancels;
    }

    public void setStatus(String paymentId, String status) {
        statuses.put(paymentId, status);
    }

    public int createCalls() {
        return createCalls.get();
    }

    public List<String> refunds() {
        return refunds;
    }

    public List<PaymentRequest> requests() {
        return requests;
    }

    @Override
    public CreatedPayment create(PaymentRequest r) {
        if (failNext) {
            failNext = false;
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán không phản hồi");
        }
        var entered = createEntered;
        if (entered != null) {
            createEntered = null;
            entered.countDown();
            try {
                createRelease.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        createCalls.incrementAndGet();
        requests.add(r);
        String id = "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        statuses.put(id, "PENDING");
        amounts.put(id, r.amount());
        return new CreatedPayment(id, "http://pay.test/pay/" + id);
    }

    @Override
    public GatewayPayment get(String merchantCode, String secret, String paymentId) {
        if (down) {
            throw unavailable();
        }
        return new GatewayPayment(paymentId, statuses.getOrDefault(paymentId, "PENDING"), amounts.getOrDefault(paymentId, 0L));
    }

    @Override
    public String cancel(String merchantCode, String secret, String paymentId) {
        if (failCancelOnce) {
            failCancelOnce = false;
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán không phản hồi");
        }
        cancels.add(paymentId);
        if ("SUCCESS".equals(statuses.get(paymentId))) {
            return "SUCCESS";
        }
        statuses.put(paymentId, "CANCELLED");
        return "CANCELLED";
    }

    @Override
    public void refund(String merchantCode, String secret, String paymentId) {
        refundCalls.add(paymentId);
        Runnable action = duringRefund;
        if (action != null) {
            duringRefund = null;
            action.run();
        }
        if (down || paymentId.equals(rejected)) {
            throw unavailable();
        }
        if (paymentId.equals(failRefundOnce)) {
            failRefundOnce = null;
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán không phản hồi");
        }
        if ("REFUNDED".equals(statuses.get(paymentId))) {
            // giống cổng thật: hoàn lần hai bị từ chối
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Giao dịch đã hoàn");
        }
        if (loseRefundResponseOnce) {
            loseRefundResponseOnce = false;
            statuses.put(paymentId, "REFUNDED");
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Hết thời gian chờ");
        }
        refunds.add(paymentId);
        statuses.put(paymentId, "REFUNDED");
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán không phản hồi");
    }
}
