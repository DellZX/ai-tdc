package com.aitdc.eval.support;

import java.util.List;

/**
 * 评测用例集来源信息。
 *
 * <p>承载 EvalService 在执行评测时输入的用例集名称与原始行内容。
 * 由 classpath 资源或本地文件读取得到,后续由 EvalService 解析为 EvalCase 列表。</p>
 *
 * @param name  用例集名称(通常为文件名,如 golden.jsonl)
 * @param lines 用例集原始文本行(JSONL 每行一条 case)
 */
public record EvalSuiteSource(String name, List<String> lines) {
}
