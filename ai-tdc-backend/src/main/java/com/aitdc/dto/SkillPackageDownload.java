package com.aitdc.dto;

/**
 * Skill 压缩包下载结果(由 SkillPackageService 组装,Controller 直接构建 ResponseEntity)。
 *
 * <p>仅用于 Service -> Controller 之间的数据传递,不直接序列化为 JSON 响应。
 * 字段使用 camelCase,无需 snake_case 转换。</p>
 *
 * @author ai-tdc
 */
public class SkillPackageDownload {

    /** ZIP 字节流(已组装完成,可直接写入响应体)。 */
    private final byte[] data;

    /** 下载文件名(已含 .zip 后缀,如 "skill-name-v1.0.0.zip")。 */
    private final String fileName;

    public SkillPackageDownload(byte[] data, String fileName) {
        this.data = data;
        this.fileName = fileName;
    }

    public byte[] getData() {
        return data;
    }

    public String getFileName() {
        return fileName;
    }
}
