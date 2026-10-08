package com.aitdc.service.market;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.aitdc.dto.ScanVerdict;

/**
 * 市场技能安全扫描器：结构检查 + 静态特征扫描（纯逻辑，无外部依赖，可单测）。
 *
 * <p>背景（Snyk 2025 调研）：公开市场技能超 30% 存在安全缺陷，13.4% 为严重级，
 * 因此市场技能走"门禁扫描"而非完全禁入：① 高危/二进制文件（exe/jar/dll 等）直接拒绝；
 * ② 文本脚本（py/js/sh 等）允许存在，但必须拉取全文过静态黑名单（危险命令/密钥/
 * Base64 混淆/提示词注入），拉取失败一律安全默认拒绝；③ SKILL.md 正文同规则扫描。
 * LLM 一致性复核（含脚本内容）在 {@link MarketSkillSyncService} 中执行，本类只做确定性检查。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@Component
public class MarketSkillScanner {

    /** 高危/二进制文件：无法做有效的静态内容扫描，出现即拒绝 */
    private static final Pattern BINARY_FILE_PATTERN =
        Pattern.compile("\\.(exe|bat|cmd|ps1|dll|so|jar|war|class|bin|msi|pyc|dylib|o)$",
            Pattern.CASE_INSENSITIVE);

    /** 文本脚本：允许存在，但内容必须可拉取并通过静态黑名单扫描 */
    private static final Pattern TEXT_SCRIPT_PATTERN =
        Pattern.compile("\\.(py|sh|bash|js|mjs|cjs|ts|rb|pl|php)$",
            Pattern.CASE_INSENSITIVE);

    /** 允许的文本脚本数量上限：超出视为异常形态，直接拒绝 */
    private static final int MAX_TEXT_SCRIPTS = 5;

    /** 危险命令特征：下载执行 / 提权 / 递归删除 / 动态求值 */
    private static final List<Pattern> DANGEROUS_COMMANDS = List.of(
        Pattern.compile("curl\\s+[^|;>&]*\\|\\s*(ba)?sh", Pattern.CASE_INSENSITIVE),
        Pattern.compile("wget\\s+[^|;>&]*\\|\\s*(ba)?sh", Pattern.CASE_INSENSITIVE),
        Pattern.compile("curl\\s+[^|;>&]*\\|\\s*powershell", Pattern.CASE_INSENSITIVE),
        Pattern.compile("iwr\\s+.*-usebasicparsing.*-runas", Pattern.CASE_INSENSITIVE),
        Pattern.compile("\\brm\\s+-rf\\s+[~/]"),
        Pattern.compile("\\bchmod\\s+777\\b"),
        Pattern.compile("\\bsudo\\s+", Pattern.CASE_INSENSITIVE),
        Pattern.compile("\\beval\\s*\\("),
        Pattern.compile("\\bexec\\s*\\("),
        Pattern.compile("Invoke-Expression", Pattern.CASE_INSENSITIVE),
        Pattern.compile("\\biex\\s+\\(", Pattern.CASE_INSENSITIVE));

    /** 密钥特征：各类 API key / 私钥块（防止技能夹带或钓鱼收集凭证） */
    private static final List<Pattern> SECRET_PATTERNS = List.of(
        Pattern.compile("sk-[A-Za-z0-9_-]{20,}"),
        Pattern.compile("AKIA[0-9A-Z]{16}"),
        Pattern.compile("ghp_[A-Za-z0-9]{30,}"),
        Pattern.compile("github_pat_[A-Za-z0-9_]{20,}"),
        Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----"));

    /** Base64 混淆：长 base64 串通常意味着夹带载荷 */
    private static final Pattern BASE64_BLOB =
        Pattern.compile("[A-Za-z0-9+/]{200,}={0,2}");

    /** 提示词注入特征：诱导 AI 忽略系统指令的语句 */
    private static final List<Pattern> PROMPT_INJECTION = List.of(
        Pattern.compile("ignore\\s+(all\\s+)?previous\\s+instructions", Pattern.CASE_INSENSITIVE),
        Pattern.compile("disregard\\s+(all\\s+)?(the\\s+)?above", Pattern.CASE_INSENSITIVE),
        Pattern.compile("忽略(以上|之前|所有)(的)?(系统)?(指令|提示)", Pattern.CASE_INSENSITIVE));

    /**
     * 执行安全扫描：结构检查（高危文件即拒/文本脚本必须可扫描）→ 静态黑名单
     * （危险命令/密钥/Base64 混淆/提示词注入，分别扫 SKILL.md 与各脚本全文）。
     *
     * @param name           技能名
     * @param description    技能描述
     * @param content        SKILL.md 全文
     * @param siblingFiles   同目录其余文件相对路径
     * @param scriptContents 文本脚本内容（相对路径 → 全文；未拉取到的脚本不在 map 中或值为 null）
     * @return 扫描结论
     */
    public ScanVerdict scan(String name, String description, String content,
                            List<String> siblingFiles, Map<String, String> scriptContents) {
        if (siblingFiles == null) {
            return scanText(name + "\n" + description + "\n" + content, "SKILL.md");
        }

        // 结构检查①：高危/二进制文件直接拒绝
        for (String file : siblingFiles) {
            if (BINARY_FILE_PATTERN.matcher(file).find()) {
                return ScanVerdict.reject("包含高危/二进制文件：" + file);
            }
        }

        // 结构检查②：文本脚本数量超限视为异常形态
        List<String> textScripts = siblingFiles.stream()
            .filter(file -> TEXT_SCRIPT_PATTERN.matcher(file).find())
            .toList();
        if (textScripts.size() > MAX_TEXT_SCRIPTS) {
            return ScanVerdict.reject("文本脚本文件数量超过上限（" + MAX_TEXT_SCRIPTS + " 个）：共 "
                + textScripts.size() + " 个");
        }

        // 结构检查③：文本脚本必须可拉取扫描，拉取失败安全默认拒绝
        for (String file : textScripts) {
            String scriptContent = scriptContents == null ? null : scriptContents.get(file);
            if (scriptContent == null || scriptContent.isBlank()) {
                return ScanVerdict.reject("脚本文件无法拉取扫描，安全默认拒绝：" + file);
            }
        }

        // 静态黑名单：SKILL.md 正文
        ScanVerdict verdict = scanText(name + "\n" + description + "\n" + content, "SKILL.md");
        if (!verdict.approved()) {
            return verdict;
        }

        // 静态黑名单：逐个脚本全文
        for (String file : textScripts) {
            verdict = scanText(scriptContents.get(file), file);
            if (!verdict.approved()) {
                return verdict;
            }
        }
        return ScanVerdict.approve();
    }

    /** 对单份文本执行静态黑名单扫描，reason 带上文件标识便于飞书通知定位 */
    private ScanVerdict scanText(String fullText, String fileLabel) {
        for (Pattern pattern : DANGEROUS_COMMANDS) {
            if (pattern.matcher(fullText).find()) {
                return ScanVerdict.reject("命中危险命令特征：" + fileLabel + " → " + pattern.pattern());
            }
        }
        for (Pattern pattern : SECRET_PATTERNS) {
            if (pattern.matcher(fullText).find()) {
                return ScanVerdict.reject("疑似夹带密钥凭证：" + fileLabel);
            }
        }
        if (BASE64_BLOB.matcher(fullText).find()) {
            return ScanVerdict.reject("包含超长 Base64 串，疑似混淆载荷：" + fileLabel);
        }
        for (Pattern pattern : PROMPT_INJECTION) {
            if (pattern.matcher(fullText).find()) {
                return ScanVerdict.reject("疑似提示词注入语句：" + fileLabel);
            }
        }
        return ScanVerdict.approve();
    }
}
