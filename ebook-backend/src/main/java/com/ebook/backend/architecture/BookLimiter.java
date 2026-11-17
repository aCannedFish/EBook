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
        public Limited() {
            super("图书详情请求过于频繁，请稍后重试。");
        }
    }

    public static final String RESOURCE = "book-detail";
    private final boolean enabled;
    private final double qps;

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

    public Entry enter() throws BlockException {
        return enabled ? SphU.entry(RESOURCE) : null;
    }

    public Map<String, Object> rule() {
        return Map.of(
                "component", "Sentinel", "resource", RESOURCE, "qps", qps, "enabled", enabled);
    }
}
