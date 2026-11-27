package com.ebook.backend.architecture;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Sentinel 对图书详情设置全局 5 QPS 规则；调用方把流控异常转换为 HTTP 429。 */
@Component
public class BookLimiter {
    public static class Limited extends RuntimeException {
        /** 构造详情接口的流控异常，交给 HTTP 异常处理器返回 429。 */
        public Limited() {
            super("图书详情请求过于频繁，请稍后重试。");
        }
    }

    public static final String RESOURCE = "book-detail";
    private final boolean enabled;
    private final double qps;

    /** 根据 enabled 与 qps 加载 book-detail 的 Sentinel 流量规则，所有书号共享资源名。 */
    public BookLimiter(
            @Value("${app.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.rate-limit.qps:5}") double qps) {
        this.enabled = enabled;
        this.qps = qps;
        if (enabled) {
            FlowRule rule = new FlowRule(RESOURCE);
            rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
            rule.setCount(qps);
            FlowRuleManager.loadRules(List.of(rule));
        }
    }

    /** 为一次详情请求申请 Sentinel 准入，返回的 Entry 由请求结束处释放。 */
    public Entry enter() throws BlockException {
        return enabled ? SphU.entry(RESOURCE) : null;
    }

    /** 读取当前实例配置供运维页面显示组件、资源、阈值与启用状态。 */
    public Map<String, Object> rule() {
        return Map.of(
                "component", "Sentinel", "resource", RESOURCE, "qps", qps, "enabled", enabled);
    }
}
