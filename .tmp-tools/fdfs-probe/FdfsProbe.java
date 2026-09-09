import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

import com.github.tobato.fastdfs.domain.fdfs.StorePath;
import com.github.tobato.fastdfs.service.FastFileStorageClient;

/**
 * FastDFS 连通性探针：独立于后端运行，验证 tobato 客户端装配、上传、
 * HTTP domain 下载、删除四个环节，抓出真实异常栈。
 * 仅用于本地排查，不属于工程代码。
 */
@SpringBootApplication
@ComponentScan(basePackageClasses = com.github.tobato.fastdfs.FdfsClientConfig.class)
public class FdfsProbe {

    public static void main(String[] args) throws Exception {
        var ctx = new SpringApplicationBuilder(FdfsProbe.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "fdfs.tracker-list=10.16.20.11:22122,10.16.20.12:22122",
                        "spring.main.banner-mode=off",
                        // 懒加载:跳过 DataSource/Redis 等无关自动配置 Bean,只初始化 tobato 客户端链路
                        "spring.main.lazy-initialization=true")
                .run();

        FastFileStorageClient client = ctx.getBean(FastFileStorageClient.class);

        // 模拟修复:Boot 4(Spring FW 7)不执行 javax @PostConstruct,手动补调 initTracker()
        var tcm = ctx.getBean(com.github.tobato.fastdfs.domain.conn.TrackerConnectionManager.class);
        System.out.println("[0] trackerList bound = " + tcm.getTrackerList());
        tcm.initTracker();
        System.out.println("[0] initTracker() invoked manually");

        // 1. 上传
        byte[] content = "fastdfs-probe-test-content".getBytes();
        StorePath path = client.uploadFile(
                "", new ByteArrayInputStream(content), (long) content.length, "txt");
        String fullPath = "/" + path.getFullPath();
        System.out.println("[1] UPLOAD OK: " + fullPath);

        // 2. HTTP domain 下载（对齐后端 FastdfsStorageService.download 的实现）
        String url = "https://inside-fastdfs.taihe.com" + fullPath;
        try (InputStream in = new URL(url).openStream()) {
            byte[] downloaded = in.readAllBytes();
            boolean match = new String(downloaded).equals(new String(content));
            System.out.println("[2] HTTP DOWNLOAD " + (match ? "OK, content match" : "MISMATCH: " + new String(downloaded)));
        }

        // 3. 删除
        client.deleteFile(path.getGroup(), path.getPath());
        System.out.println("[3] DELETE OK");

        System.exit(0);
    }
}
