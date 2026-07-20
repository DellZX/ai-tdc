package com.aitdc.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillInstall;

@Service
public class SkillService {

    private final SkillMapper skillMapper;

    public SkillService(SkillMapper skillMapper) {
        this.skillMapper = skillMapper;
    }

    public List<Skill> listPublicSkills() {
        return skillMapper.selectAllPublic();
    }

    public Skill getSkillById(Long id) {
        return skillMapper.selectById(id);
    }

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

    public List<Skill> listInstalledSkills(Integer userId) {
        return skillMapper.selectInstalledByUserId(userId);
    }

    public List<Skill> searchPublic(String kw) {
        if (kw == null || kw.isBlank()) {
            return skillMapper.selectAllPublic().stream().limit(10).toList();
        }
        return skillMapper.searchPublic(kw);
    }

    @Transactional
    public boolean uninstallSkill(Long skillId, Integer userId) {
        SkillInstall existing = skillMapper.selectInstallBySkillIdAndUserId(skillId, userId);
        if (existing == null) {
            return false;
        }
        skillMapper.uninstall(skillId, userId);
        skillMapper.decrementDownloads(skillId);
        return true;
    }

    public Skill createSkill(Skill s) {
        s.setIsPublic(1);
        s.setIsDeleted(0);
        s.setDownloads(0);
        s.setFeishuEnabled(0);
        s.setCreatedAt(LocalDateTime.now());
        s.setUpdatedAt(LocalDateTime.now());
        if (s.getCatalog() == null) {
            s.setCatalog("[]");
        }
        skillMapper.insertSkill(s);
        return s;
    }

    public boolean deleteSkill(Long id, Integer userId) {
        return skillMapper.softDeleteSkill(id, userId) > 0;
    }

    public Skill findByNameAndOwner(String name, Integer uid) {
        return skillMapper.selectByNameAndOwner(name, uid);
    }

    public List<Map<String, Object>> getLeaderboard() {
        return skillMapper.selectLeaderboard();
    }
}
