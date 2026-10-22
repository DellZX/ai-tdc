package com.aitdc.task;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.aitdc.mapper.BridgeGroupMapper;
import com.aitdc.model.BridgeGroup;
import com.aitdc.service.feishu.FeishuService;

/**
 * AI 建群生命周期维护任务。
 *
 * <p>人工桥接咨询群（找产品/找研发）自动解散节奏（用户确认方案）：</p>
 * <ul>
 *   <li>满 7 天 → 机器人在群里发提醒「还有 3 天到期」，状态推进为已提醒</li>
 *   <li>满 10 天 → 先发解散预告，再调用飞书解散群，状态推进为已解散</li>
 * </ul>
 *
 * <p>流程（四段分层）：①查询到期群 ②逐条处理 ③飞书动作 ④回写状态。
 * 单条失败仅告警不中断整批；提醒仅在状态从存续推进成功后发送（防并发重复）；
 * 解散失败（含群已被手动解散）统一推进终态，避免每天重试打扰。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
@Component
public class BridgeGroupMaintenanceJob {

    private static final Logger log = LoggerFactory.getLogger(BridgeGroupMaintenanceJob.class);

    private final FeishuService feishuService;
    private final BridgeGroupMapper bridgeGroupMapper;

    public BridgeGroupMaintenanceJob(FeishuService feishuService, BridgeGroupMapper bridgeGroupMapper) {
        this.feishuService = feishuService;
        this.bridgeGroupMapper = bridgeGroupMapper;
    }

    /** 每天上午 9 点扫描到期群：先提醒、后解散 */
    @Scheduled(cron = "0 0 9 * * ?")
    public void maintainBridgeGroups() {
        remindDueGroups();
        dissolveDueGroups();
    }

    /** 满 7 天仍存续的群：发到期提醒 */
    private void remindDueGroups() {
        List<BridgeGroup> dueList = bridgeGroupMapper.selectRemindDue();
        if (dueList.isEmpty()) {
            return;
        }
        log.info("Bridge group remind: count={}", dueList.size());
        for (BridgeGroup group : dueList) {
            // 先抢状态推进再发消息：0 行受影响 = 已被并发处理，跳过
            if (bridgeGroupMapper.markReminded(group.getId()) == 0) {
                continue;
            }
            try {
                feishuService.sendGroupTextMessage(group.getChatId(),
                        "本群由 AI-TDC 创建已满 7 天，将于 3 天后自动解散。"
                                + "如问题尚未解决，请尽快在群内沟通，或将重要信息留存；"
                                + "如已解决可手动解散本群。");
            } catch (Exception e) {
                // 提醒发送失败：状态已推进不再重发，群里少一条提醒可接受
                log.warn("Bridge group remind send failed: chatId={}", group.getChatId(), e);
            }
        }
    }

    /** 满 10 天且已提醒的群：发解散预告后解散 */
    private void dissolveDueGroups() {
        List<BridgeGroup> dueList = bridgeGroupMapper.selectDissolveDue();
        if (dueList.isEmpty()) {
            return;
        }
        log.info("Bridge group dissolve: count={}", dueList.size());
        for (BridgeGroup group : dueList) {
            try {
                feishuService.sendGroupTextMessage(group.getChatId(),
                        "本群由 AI-TDC 创建已满 10 天，即将自动解散。感谢使用，有新问题欢迎随时通过 AI 助手再次发起。");
            } catch (Exception e) {
                // 预告失败不阻断解散（到期必须执行）
                log.warn("Bridge group dissolve notice send failed: chatId={}", group.getChatId(), e);
            }
            try {
                feishuService.dissolveGroup(group.getChatId());
            } catch (Exception e) {
                // 群可能已被手动解散或接口异常：统一推进终态，避免每天重试打扰
                log.warn("Bridge group dissolve failed (mark dissolved anyway): chatId={}", group.getChatId(), e);
            }
            bridgeGroupMapper.markDissolved(group.getId());
        }
    }
}
