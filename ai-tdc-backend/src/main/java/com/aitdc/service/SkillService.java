package com.aitdc.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillInstall;

/**
 * Skill 技能市场服务。
 *
 * <p>提供公开技能列表查询、技能详情、用户安装与已安装列表。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
@Service
public class SkillService {

    private final SkillMapper skillMapper;

    public SkillService(SkillMapper skillMapper) {
        this.skillMapper = skillMapper;
    }

    /**
     * 获取所有公开技能列表。
     *
     * @return 公开技能列表（按下载量降序）
     */
    public List<Skill> listPublicSkills() {
        return skillMapper.selectAllPublic();
    }

    /**
     * 根据 ID 获取技能详情。
     *
     * @param id 技能 ID
     * @return 技能对象，不存在则返回 null
     */
    public Skill getSkillById(Long id) {
        return skillMapper.selectById(id);
    }

    /**
     * 安装技能（若未安装则记录安装并自增下载量）。
     *
     * @param skillId 技能 ID
     * @param userId  用户 ID
     * @return true 表示新安装成功，false 表示已安装过
     */
    public boolean installSkill(Long skillId, Integer userId) {
        SkillInstall existing = skillMapper.selectInstallBySkillIdAndUserId(skillId, userId);
        if (existing != null) {
            return false;
        }
        SkillInstall record = new SkillInstall();
        record.setSkillId(skillId);
        record.setUserId(userId);
        skillMapper.insertInstall(record);
        skillMapper.incrementDownloads(skillId);
        return true;
    }

    /**
     * 获取用户已安装的技能列表。
     *
     * @param userId 用户 ID
     * @return 已安装技能列表（按安装时间倒序）
     */
    public List<Skill> listInstalledSkills(Integer userId) {
        return skillMapper.selectInstalledByUserId(userId);
    }
}
