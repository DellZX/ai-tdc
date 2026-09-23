package com.aitdc.service.market;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.aitdc.dto.ScanVerdict;

/**
 * 市场技能安全扫描器：结构检查 + 静态特征扫描（纯逻辑，无外部依赖，可单测）。
 *
 * <p>背景（Snyk 2025 调研）：公开市场技能超 30% 存在安全缺陷，13.4% 为严重级，
 * 因此市场技能一律走"只允许纯 Markdown + 静态黑名单扫描"的门禁。
 * LLM 一致性复核在 {@link MarketSkillSyncService} 中执行，本类只做确定性检查。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@Component
public class MarketSkillScanner {

    /** 允许的形态：只允许纯 Markdown 技能，含任何脚本/可执行文件一律拒绝 */
    private static final Pattern SCRIPT_FILE_PATTERN =
        Pattern.compile("\\.(py|sh|bash|js|mjs|cjs|ts|exe|bat|cmd|ps1|rb|pl|php|dll|so|jar)$",
            Pattern.CASE_INSENSITIVE);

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
     * 执行安全扫描：结构检查（含脚本即拒）→ 静态黑名单（危险命令/密钥/Base64 混淆/提示词注入）。
     *
     * @param name         技能名
     * @param description  技能描述
     * @param content      SKILL.md 全文
     * @param siblingFiles 同目录其余文件相对路径
     * @return 扫描结论
     */
    public ScanVerdict scan(String name, String description, String content, List<String> siblingFiles) {
        // 结构检查：含脚本文件直接拒绝（市场技能只允许 MARKDOWN_ONLY）
        if (siblingFiles != null) {
            for (String file : siblingFiles) {
                if (SCRIPT_FILE_PATTERN.matcher(file).find()) {
                    return ScanVerdict.reject("包含脚本文件：" + file);
                }
            }
        }

        String fullText = name + "\n" + description + "\n" + content;
        for (Pattern pattern : DANGEROUS_COMMANDS) {
            if (pattern.matcher(fullText).find()) {
                return ScanVerdict.reject("命中危险命令特征：" + pattern.pattern());
            }
        }
        for (Pattern pattern : SECRET_PATTERNS) {
            if (pattern.matcher(fullText).find()) {
                return ScanVerdict.reject("疑似夹带密钥凭证");
            }
        }
        if (BASE64_BLOB.matcher(fullText).find()) {
            return ScanVerdict.reject("包含超长 Base64 串，疑似混淆载荷");
        }
        for (Pattern pattern : PROMPT_INJECTION) {
            if (pattern.matcher(fullText).find()) {
                return ScanVerdict.reject("疑似提示词注入语句");
            }
        }
        return ScanVerdict.approve();
    }
}
