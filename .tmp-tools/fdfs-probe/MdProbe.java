import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.data.MutableDataSet;
import com.vladsch.flexmark.ext.tables.TablesExtension;

import java.util.List;

/** flexmark 解析探针：打印顶层节点类型与子节点详情，排查段落丢失问题 */
public class MdProbe {
    public static void main(String[] args) {
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, List.of(TablesExtension.create()));
        Parser parser = Parser.builder(options).build();

        String md = "# FastDFS存储验证测试\n\n本测试用于验证 FastDFS 文件存储系统的基本功能。\n\n| 测试项 | 结果 |\n|--------|------|\n| 文件上传 | 成功 |\n| 文件下载 | 一致 |";
        Node doc = parser.parse(md);

        for (Node node : doc.getChildren()) {
            System.out.println("TOP: " + node.getClass().getSimpleName()
                    + " chars=[" + node.getChildChars() + "]"
                    + " hasChildren=" + node.hasChildren());
            for (Node child : node.getChildren()) {
                System.out.println("   SUB: " + child.getClass().getSimpleName()
                        + " chars=[" + child.getChildChars() + "]"
                        + " len=" + child.getChildChars().length()
                        + " hasChildren=" + child.hasChildren());
            }
        }
    }
}
