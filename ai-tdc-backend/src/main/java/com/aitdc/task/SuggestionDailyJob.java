package com.aitdc.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.aitdc.service.suggestion.SuggestionService;

/**
 * 建议词每日生成任务：每晚为近 7 天活跃用户逐人生成专属建议词入库（source=ai，user_id=本人）。
 *
 * <p>生成依据 = 该用户画像事实 + 近 30 天真实提问，能力清单按用户权限过滤；
 * 每人专属池上限 50 条，超出自动滚动淘汰。生成与入库逻辑在
 * SuggestionService.generateForActiveUsers（管理端"立即生成"接口共用）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-28
 */
@Component
public class SuggestionDailyJob {

    private static final Logger log = LoggerFactory.getLogger(SuggestionDailyJob.class);

    private final SuggestionService suggestionService;

    public SuggestionDailyJob(SuggestionService suggestionService) {
        this.suggestionService = suggestionService;
    }

    /** 每天凌晨 2 点为活跃用户生成当日专属建议词 */
    @Scheduled(cron = "0 0 2 * * ?")
    public void generateDailySuggestions() {
        int count = suggestionService.generateForActiveUsers();
        log.info("Suggestion daily job done: inserted={}", count);
    }
}
