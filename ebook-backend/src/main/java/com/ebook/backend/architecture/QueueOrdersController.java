package com.ebook.backend.architecture;

import com.ebook.backend.entity.CartItem;
import com.ebook.backend.repository.CartItemRepository;
import com.ebook.backend.repository.UserRepository;
import com.ebook.backend.security.CurrentUser;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 现有书城的异步结算接口，返回排队编号；SSE 与状态查询均校验订单归属。 */
@RestController
@RequestMapping("/api/orders")
@Profile("!test")
public class QueueOrdersController {
    private final OrderEvents events;
    private final CurrentUser identity;
    private final CartItemRepository carts;
    private final UserRepository users;

    /** 注入任务服务、身份校验和购物车、用户仓库，供提交和订阅接口共用。 */
    public QueueOrdersController(
            OrderEvents events,
            CurrentUser identity,
            CartItemRepository carts,
            UserRepository users) {
        this.events = events;
        this.identity = identity;
        this.carts = carts;
        this.users = users;
    }

    /** 外部下单参数。fromCart 决定明细来源，simulateFailure 控制管理员的入库故障演示。 */
    public record Submit(
            List<OrderCommand.Line> items, boolean simulateFailure, boolean fromCart) {}

    /** 读取已登录用户的选中商品或显式购买明细，校验数量与权限，生成请求编号并返回 HTTP 202。 */
    @PostMapping
    public ResponseEntity<Map<String, Object>> submit(@RequestBody Submit body) {
        var user = identity.principal();
        if (body.simulateFailure()) {
            identity.adminId(null);
        }
        // 购物车结算从当前身份读取勾选行；运行检查页直接传 items，两种方式共用后续校验。
        List<OrderCommand.Line> lines =
                body.fromCart()
                        ? carts.findByUserId(user.id()).stream()
                                .filter(CartItem::getSelected)
                                .map(item -> new OrderCommand.Line(item.getBookId(), item.getQty()))
                                .toList()
                        : body.items();
        if (lines == null
                || lines.isEmpty()
                || lines.stream()
                        .anyMatch(
                                line ->
                                        line == null
                                                || line.bookId() == null
                                                || line.qty() < 1
                                                || line.qty() > 4)
                || lines.stream().map(OrderCommand.Line::bookId).distinct().count()
                        != lines.size()) {
            throw new IllegalArgumentException("请提交不重复的图书，每本数量为1至4");
        }
        String username = users.findById(user.id()).orElseThrow().getUsername();
        OrderCommand command =
                new OrderCommand(
                        UUID.randomUUID().toString(),
                        user.id(),
                        username,
                        lines,
                        body.simulateFailure(),
                        body.fromCart());
        return ResponseEntity.accepted().body(events.submit(command));
    }

    /** 按排队编号读取任务，校验记录的 userId 后返回快照。 */
    @GetMapping("/{id}")
    public Map<String, Object> job(@PathVariable String id) {
        Map<String, Object> job = events.job(id);
        identity.requireSelf(((Number) job.get("userId")).longValue());
        return job;
    }

    /** 复用任务查询完成归属校验，再为该编号打开 text/event-stream。 */
    @GetMapping(value = "/{id}/stream", produces = "text/event-stream")
    public SseEmitter stream(@PathVariable String id) {
        job(id);
        return events.stream(id);
    }
}
