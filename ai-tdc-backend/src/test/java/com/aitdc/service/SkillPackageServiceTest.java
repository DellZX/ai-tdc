package com.aitdc.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import com.aitdc.mapper.SkillFileMapper;
import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;

/** SkillPackageService 同名覆盖更新权限校验测试（纯 mock，无 Spring 上下文） */
class SkillPackageServiceTest {

    private static final String SKILL_MD = """
            ---
            name: 测试技能
            description: 测试技能描述
            version: 2.0.0
            %s---

            # 正文
            """;

    @TempDir
    Path tempDir;

    private SkillMapper skillMapper;
    private SkillFileMapper skillFileMapper;
    private SkillPackageService service;

    @BeforeEach
    void setUp() {
        skillMapper = mock(SkillMapper.class);
        skillFileMapper = mock(SkillFileMapper.class);
        service = new SkillPackageService(skillMapper, skillFileMapper);
    }

    /** 打一个最小 ZIP 包（SKILL.md + 一个 references 文件），global 控制全局标记行 */
    private MockMultipartFile buildZip(String globalLine, String zipName) throws IOException {
        String front = String.format(SKILL_MD, globalLine);
        Path dir = Files.createDirectory(tempDir.resolve(zipName));
        Files.writeString(dir.resolve("SKILL.md"), front, StandardCharsets.UTF_8);
        Files.createDirectories(dir.resolve("references"));
        Files.writeString(dir.resolve("references/notes.md"), "细节内容", StandardCharsets.UTF_8);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            zos.putNextEntry(new ZipEntry(zipName + "/SKILL.md"));
            zos.write(Files.readAllBytes(dir.resolve("SKILL.md")));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry(zipName + "/references/notes.md"));
            zos.write(Files.readAllBytes(dir.resolve("references/notes.md")));
            zos.closeEntry();
        }
        // .zip 文件名满足 validateZipFile，内容走 getBytes()
        return new MockMultipartFile("file", "skill.zip", "application/zip", bos.toByteArray());
    }

    /** 构造库中已存在的同名技能 */
    private Skill existingSkill(Long id, Integer ownerId, boolean global, String status) {
        Skill s = new Skill();
        s.setId(id);
        s.setName("测试技能");
        s.setOwnerId(ownerId);
        s.setIsGlobal(global);
        s.setStatus(status);
        s.setIsDeleted(0);
        return s;
    }

    @Test
    void adminOverwritesGlobalSkillKeepingId() throws IOException {
        when(skillMapper.selectByName("测试技能"))
            .thenReturn(existingSkill(23L, 88, true, "published"));

        Skill result = service.processUpload(
            buildZip("global: true\n", "pkg-a"), 1, "admin", true);

        // 覆盖更新：id 沿用旧记录，不 insert 新行
        assertEquals(23L, result.getId());
        verify(skillMapper, never()).insertSkill(any(Skill.class));
        verify(skillMapper).updateSkillPublishMeta(
            eq(23L), eq("测试技能描述"), any(), eq(Boolean.TRUE),
            any(), any(), any(), any(), any());
        // 文件全量替换：先删后插，新包 2 个文件
        verify(skillFileMapper).deleteBySkillId(23L);
        ArgumentCaptor<List<SkillFile>> captor = ArgumentCaptor.forClass(List.class);
        verify(skillFileMapper).batchInsert(captor.capture());
        assertEquals(2, captor.getValue().size());
    }

    @Test
    void nonAdminCannotOverwriteGlobalSkill() throws IOException {
        when(skillMapper.selectByName("测试技能"))
            .thenReturn(existingSkill(23L, 88, true, "published"));

        assertThrows(IllegalArgumentException.class, () -> service.processUpload(
            buildZip("global: true\n", "pkg-b"), 2, "普通用户", false));
        verify(skillFileMapper, never()).deleteBySkillId(any());
    }

    @Test
    void ownerOverwritesOwnNormalSkill() throws IOException {
        when(skillMapper.selectByName("测试技能"))
            .thenReturn(existingSkill(7L, 2, false, "published"));

        Skill result = service.processUpload(
            buildZip("", "pkg-c"), 2, "作者本人", false);

        assertEquals(7L, result.getId());
        verify(skillMapper).updateSkillPublishMeta(
            eq(7L), eq("测试技能描述"), any(), eq(Boolean.FALSE),
            any(), any(), any(), any(), any());
        verify(skillFileMapper).deleteBySkillId(7L);
    }

    @Test
    void othersCannotOverwriteNormalSkill() throws IOException {
        when(skillMapper.selectByName("测试技能"))
            .thenReturn(existingSkill(7L, 2, false, "published"));

        assertThrows(IllegalArgumentException.class, () -> service.processUpload(
            buildZip("", "pkg-d"), 3, "路人", true));
        verify(skillFileMapper, never()).deleteBySkillId(any());
    }

    @Test
    void softDeletedNameIsRejected() throws IOException {
        Skill deleted = existingSkill(9L, 1, false, "published");
        deleted.setIsDeleted(1);
        when(skillMapper.selectByName("测试技能")).thenReturn(deleted);

        assertThrows(IllegalArgumentException.class, () -> service.processUpload(
            buildZip("", "pkg-e"), 1, "admin", true));
        verify(skillFileMapper, never()).deleteBySkillId(any());
    }
}
