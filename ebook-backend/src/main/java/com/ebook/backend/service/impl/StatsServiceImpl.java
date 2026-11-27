package com.ebook.backend.service.impl;

import com.ebook.backend.dto.BookSalesStatResponse;
import com.ebook.backend.dto.MyPurchaseStatItemResponse;
import com.ebook.backend.dto.MyPurchaseStatResponse;
import com.ebook.backend.dto.OrderItemResponse;
import com.ebook.backend.dto.OrderResponse;
import com.ebook.backend.dto.UserSpendingStatResponse;
import com.ebook.backend.entity.Book;
import com.ebook.backend.entity.User;
import com.ebook.backend.exception.ResourceNotFoundException;
import com.ebook.backend.repository.BookRepository;
import com.ebook.backend.repository.UserRepository;
import com.ebook.backend.service.OrderService;
import com.ebook.backend.service.StatsService;
import com.ebook.backend.service.support.AdminGuard;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** {@link StatsService} 的 Spring 实现。 */
@Service
public class StatsServiceImpl implements StatsService {

    private final OrderService orderService;
    private final UserRepository userRepository;
    private final BookRepository bookRepository;

    /** 注入当前订单服务及用户、图书仓库，使用成交明细计算统计结果。 */
    public StatsServiceImpl(
            OrderService orderService,
            UserRepository userRepository,
            BookRepository bookRepository) {
        this.orderService = orderService;
        this.userRepository = userRepository;
        this.bookRepository = bookRepository;
    }

    /** 检查管理员身份，按书目合计销量与成交金额，按销量降序返回。 */
    @Override
    public List<BookSalesStatResponse> bookSalesRanking(
            Long operatorId, LocalDateTime from, LocalDateTime to) {
        AdminGuard.ensureAdmin(userRepository, operatorId);
        Map<Long, BookSalesStatResponse> stats = new HashMap<>();
        for (OrderResponse order : eligibleOrders(from, to, null, operatorId)) {
            for (OrderItemResponse item : order.getItems()) {
                BookSalesStatResponse row =
                        stats.computeIfAbsent(
                                item.getBookId(),
                                bookId -> {
                                    BookSalesStatResponse created = new BookSalesStatResponse();
                                    created.setBookId(bookId);
                                    Book book = bookRepository.findById(bookId).orElse(null);
                                    created.setTitle(book == null ? "未知书籍" : book.getTitle());
                                    created.setTotalQty(0);
                                    created.setTotalAmount(0);
                                    return created;
                                });
                row.setTotalQty(row.getTotalQty() + item.getQty());
                row.setTotalAmount(row.getTotalAmount() + item.getQty() * item.getUnitPrice());
            }
        }
        return stats.values().stream()
                .sorted(Comparator.comparing(BookSalesStatResponse::getTotalQty).reversed())
                .toList();
    }

    /** 按用户汇总时间范围内的购买数量与成交金额，以总金额排序。 */
    @Override
    public List<UserSpendingStatResponse> userSpendingRanking(
            Long operatorId, LocalDateTime from, LocalDateTime to) {
        AdminGuard.ensureAdmin(userRepository, operatorId);
        Map<Long, UserSpendingStatResponse> stats = new HashMap<>();
        Map<Long, String> usernames =
                userRepository.findAll().stream()
                        .collect(java.util.stream.Collectors.toMap(User::getId, User::getUsername));

        for (OrderResponse order : eligibleOrders(from, to, null, operatorId)) {
            UserSpendingStatResponse row =
                    stats.computeIfAbsent(
                            order.getUserId(),
                            userId -> {
                                UserSpendingStatResponse created = new UserSpendingStatResponse();
                                created.setUserId(userId);
                                created.setUsername(usernames.getOrDefault(userId, "未知用户"));
                                created.setTotalQty(0);
                                created.setTotalAmount(0);
                                return created;
                            });
            for (OrderItemResponse item : order.getItems()) {
                row.setTotalQty(row.getTotalQty() + item.getQty());
                row.setTotalAmount(row.getTotalAmount() + item.getQty() * item.getUnitPrice());
            }
        }
        return stats.values().stream()
                .sorted(Comparator.comparing(UserSpendingStatResponse::getTotalAmount).reversed())
                .toList();
    }

    /** 读取一个用户的有效订单，按书号合计数量和金额，再计算个人合计。 */
    @Override
    public MyPurchaseStatResponse myPurchaseStats(
            Long userId, LocalDateTime from, LocalDateTime to) {
        userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("user not found: " + userId));

        Map<Long, MyPurchaseStatItemResponse> stats = new HashMap<>();
        for (OrderResponse order : eligibleOrders(from, to, userId, null)) {
            for (OrderItemResponse item : order.getItems()) {
                MyPurchaseStatItemResponse row =
                        stats.computeIfAbsent(
                                item.getBookId(),
                                bookId -> {
                                    MyPurchaseStatItemResponse created =
                                            new MyPurchaseStatItemResponse();
                                    created.setBookId(bookId);
                                    Book book = bookRepository.findById(bookId).orElse(null);
                                    created.setTitle(book == null ? "未知书籍" : book.getTitle());
                                    created.setQty(0);
                                    created.setAmount(0);
                                    return created;
                                });
                row.setQty(row.getQty() + item.getQty());
                row.setAmount(row.getAmount() + item.getQty() * item.getUnitPrice());
            }
        }

        MyPurchaseStatResponse response = new MyPurchaseStatResponse();
        response.setItems(
                stats.values().stream()
                        .sorted(Comparator.comparing(MyPurchaseStatItemResponse::getQty).reversed())
                        .toList());
        response.setTotalQty(
                response.getItems().stream().mapToInt(MyPurchaseStatItemResponse::getQty).sum());
        response.setTotalAmount(
                response.getItems().stream().mapToInt(MyPurchaseStatItemResponse::getAmount).sum());
        return response;
    }

    /** 统计直接读取订单服务，和订单页面保持同一数据源。 */
    private List<OrderResponse> eligibleOrders(
            LocalDateTime from, LocalDateTime to, Long userId, Long operatorId) {
        List<OrderResponse> orders =
                userId == null
                        ? orderService.getAllOrdersForAdmin(operatorId, from, to, null)
                        : orderService.getOrders(userId, from, to, null);
        return orders.stream().filter(order -> !"cancelled".equals(order.getStatus())).toList();
    }
}
