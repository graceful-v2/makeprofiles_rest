package com.make_profile.service.impl.payment;

import java.time.LocalDateTime;
import java.util.UUID;

import com.make_profile.dto.payment.PaymentDto;
import com.make_profile.dto.payment.PaymentOrderDto;
import com.make_profile.entity.common.payment.PaymentOrderEntity;
import com.make_profile.repository.common.payment.PaymentOrderRepository;
import com.make_profile.repository.user.UserRepository;
import com.make_profile.service.payment.PaymentService;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import org.json.JSONObject;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentServiceImpl implements PaymentService {
    private final PaymentOrderRepository orders;
    private final UserRepository users;
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final ModelMapper mapper;
    private final String key;
    private final String secret;
    private final String webhookSecret;
    private final boolean enabled;

    public PaymentServiceImpl(PaymentOrderRepository orders, UserRepository users, JdbcTemplate db,
            TransactionTemplate transactions, ModelMapper mapper,
            @Value("${MAKEPROFILES_RAZORPAY_KEY:}") String key, @Value("${MAKEPROFILES_RAZORPAY_SECRET:}") String secret,
            @Value("${MAKEPROFILES_RAZORPAY_WEBHOOK_SECRET:}") String webhookSecret,
            @Value("${MAKEPROFILES_PAYMENTS_ENABLED:false}") boolean enabled) {
        this.orders = orders;
        this.users = users;
        this.db = db;
        this.transactions = transactions;
        this.mapper = mapper;
        this.key = key;
        this.secret = secret;
        this.webhookSecret = webhookSecret;
        this.enabled = enabled;
    }

    private RazorpayClient provider() throws RazorpayException {
        if (!enabled || !key.startsWith("rzp_test_") || secret.isBlank())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Checkout is unavailable.");
        return new RazorpayClient(key, secret);
    }

    private long currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long id = auth == null ? null : users.getUserId(auth.getName());
        if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return id;
    }

    @Override
    public PaymentOrderDto generatePayment(PaymentOrderDto request) {
        long user = currentUser();
        Integer amount = request.getAmount();
        if (amount == null || amount < 1000 || amount % 100 != 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a whole rupee amount of at least ₹10.");
        try {
            var order = provider().orders.create(new JSONObject().put("amount", amount).put("currency", "INR"));
            var entity = new PaymentOrderEntity();
            entity.setAmount(amount);
            entity.setOrderId(order.get("id"));
            entity.setCurrency("INR");
            entity.setStatus("created");
            entity.setCreatedDate(LocalDateTime.now());
            entity.setUserId(user);
            entity.setTransactionId(UUID.randomUUID().toString());
            var result = mapper.map(orders.save(entity), PaymentOrderDto.class);
            result.setCheckoutKey(key);
            return result;
        } catch (RazorpayException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Checkout could not start.");
        }
    }

    @Override
    public boolean savePayment(PaymentDto request) {
        long user = currentUser();
        PaymentOrderEntity order = orders.getPaymentOrder(request.getOrderId());
        if (order == null || !order.getUserId().equals(user))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if ("Cancelled".equalsIgnoreCase(request.getPaymentStatus())) {
            db.update("UPDATE payment_orders SET status='cancelled' WHERE id=? AND status='created'", order.getId());
            return false;
        }
        if (!"Completed".equalsIgnoreCase(request.getPaymentStatus()) || request.getPaymentId() == null
                || request.getSignature() == null) return false;
        try {
            var fields = new JSONObject().put("razorpay_order_id", order.getOrderId())
                    .put("razorpay_payment_id", request.getPaymentId()).put("razorpay_signature", request.getSignature());
            if (!Utils.verifyPaymentSignature(fields, secret)) return false;
            return reconcile(order, request.getPaymentId());
        } catch (RazorpayException failure) {
            return false;
        }
    }

    public void webhook(String body, String signature) {
        if (!enabled || webhookSecret.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        boolean trusted;
        try {
            trusted = Utils.verifyWebhookSignature(body, signature, webhookSecret);
        } catch (RazorpayException invalid) {
            trusted = false;
        }
        if (!trusted) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var event = new JSONObject(body);
        if (!"payment.captured".equals(event.optString("event")) && !"payment.failed".equals(event.optString("event"))) return;
        var payment = event.getJSONObject("payload").getJSONObject("payment").getJSONObject("entity");
        var order = orders.getPaymentOrder(payment.optString("order_id"));
        if (order == null) return;
        if ("payment.failed".equals(event.optString("event"))) {
            db.update("UPDATE payment_orders SET status='failed' WHERE id=? AND status IN ('created','cancelled')", order.getId());
            return;
        }
        try {
            if (!reconcile(order, payment.getString("id"))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        } catch (RazorpayException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        }
    }

    private boolean reconcile(PaymentOrderEntity order, String paymentId) throws RazorpayException {
        var payment = provider().payments.fetch(paymentId);
        if (!"captured".equals(payment.get("status")) || !order.getOrderId().equals(payment.get("order_id"))
                || !order.getCurrency().equals(payment.get("currency"))
                || order.getAmount() != ((Number) payment.get("amount")).intValue()) return false;
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            db.queryForObject("SELECT id FROM user WHERE id=? FOR UPDATE", Long.class, order.getUserId());
            int updated = db.update("""
                    UPDATE payment_orders SET status='completed', provider_payment_id=?
                    WHERE id=? AND status <> 'completed'
                    """, paymentId, order.getId());
            if (updated == 0) return paymentId.equals(db.queryForObject(
                    "SELECT provider_payment_id FROM payment_orders WHERE id=?", String.class, order.getId()));
            double credits = order.getAmount() / 200.0;
            int affected = db.update("""
                    UPDATE credits SET credit_available=COALESCE(credit_available,0)+?, payment_date=CURRENT_DATE
                    WHERE user_id=?
                    """, credits, order.getUserId());
            if (affected == 0) {
                db.update("INSERT INTO credits(user_id,credit_available,credit_used,payment_date) VALUES(?,?,0,CURRENT_DATE)",
                        order.getUserId(), credits);
            } else if (affected != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Credit balance needs reconciliation.");
            }
            return true;
        }));
    }

    public java.util.List<java.util.Map<String, Object>> history() {
        return db.queryForList("""
                SELECT order_id, amount, currency, status, created_date FROM payment_orders
                WHERE user_id=? ORDER BY created_date DESC LIMIT 100
                """, currentUser());
    }

    public boolean recover(String orderId) {
        long user = currentUser();
        var order = orders.getPaymentOrder(orderId);
        if (order == null || !order.getUserId().equals(user)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if ("completed".equals(order.getStatus())) return true;
        try {
            for (var payment : provider().orders.fetchPayments(order.getOrderId())) {
                if ("captured".equals(payment.get("status")) && reconcile(order, payment.get("id"))) return true;
            }
            return false;
        } catch (RazorpayException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Payment status is temporarily unavailable.");
        }
    }
}
