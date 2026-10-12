package com.aitdc.rag;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.nio.file.Path;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

/**
 * 本地测试辅助：生成带 2 张内嵌图片（图内含中文文字）的测试 docx，
 * 用于手动验证 RAG 图片转写管线（生成文件路径见测试方法内注释）。
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
class GenImageTestDocxTest {

    /** 生成一张白底黑字 PNG（图片内文字用于验证 VLM 转写是否准确） */
    private byte[] createTextPng(String text) throws Exception {
        BufferedImage image = new BufferedImage(420, 110, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.setColor(Color.BLACK);
        g.setFont(new Font("Microsoft YaHei", Font.BOLD, 32));
        g.drawString(text, 20, 70);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void genTestDocx() throws Exception {
        Path target = Path.of("target", "图片转写本地测试.docx");
        try (XWPFDocument doc = new XWPFDocument()) {
            XWPFParagraph title = doc.createParagraph();
            title.createRun().setText("图片转写本地测试文档");

            // 第 1 张图：插入段落内嵌图
            XWPFRun run1 = doc.createParagraph().createRun();
            run1.setText("下面是第一张图片：");
            try (ByteArrayInputStream in1 = new ByteArrayInputStream(createTextPng("第一张图：TDC订单量12345"))) {
                // POI 5.x:addPicture 用 PictureType + EMU(int),Units.toEMU 换算像素
                run1.addPicture(in1, org.apache.poi.common.usermodel.PictureType.PNG,
                        "pic1.png", org.apache.poi.util.Units.toEMU(380), org.apache.poi.util.Units.toEMU(100));
            }

            XWPFParagraph mid = doc.createParagraph();
            mid.createRun().setText("登录公司内网后，点击办公OA进入工作台。");

            // 第 2 张图
            XWPFRun run2 = doc.createParagraph().createRun();
            run2.setText("下面是第二张图片：");
            try (ByteArrayInputStream in2 = new ByteArrayInputStream(createTextPng("第二张图：审批流程 6 个节点"))) {
                run2.addPicture(in2, org.apache.poi.common.usermodel.PictureType.PNG,
                        "pic2.png", org.apache.poi.util.Units.toEMU(380), org.apache.poi.util.Units.toEMU(100));
            }

            XWPFParagraph tail = doc.createParagraph();
            tail.createRun().setText("以上为测试内容。");

            try (FileOutputStream fos = new FileOutputStream(target.toFile())) {
                doc.write(fos);
            }
        }
        System.out.println("[TEST] 测试 docx 已生成: " + target.toAbsolutePath());
    }
}
