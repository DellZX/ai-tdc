package com.aitdc.service.sandbox;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.aitdc.mapper.SandboxDatasetMapper;
import com.aitdc.mapper.SandboxRecordMapper;
import com.aitdc.model.SandboxDataset;
import com.aitdc.model.SandboxRecord;

/**
 * 数据沙箱服务。
 *
 * <p>负责把对话中抓取到的结构化数据按"数据集 + 数据行(JSON)"组织起来持久化，
 * 支持按名称复用已有数据集、追加数据行、查询与删除。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Service
public class SandboxService {

    /** 批量插入分批大小：控制单条 SQL 的 VALUES 行数（IN/绑定变量上限内） */
    private static final int BATCH_SIZE = 500;

    private final SandboxDatasetMapper datasetMapper;
    private final SandboxRecordMapper recordMapper;

    public SandboxService(SandboxDatasetMapper datasetMapper, SandboxRecordMapper recordMapper) {
        this.datasetMapper = datasetMapper;
        this.recordMapper = recordMapper;
    }

    /**
     * 获取或创建数据集：按名称复用已有数据集，否则新建。
     */
    public SandboxDataset ensureDataset(String name, String sourceUrl, String remark, String creator) {
        SandboxDataset existing = datasetMapper.selectByName(name.trim());
        if (existing != null) {
            return existing;
        }
        SandboxDataset dataset = new SandboxDataset();
        dataset.setName(name.trim());
        dataset.setSourceUrl(sourceUrl);
        dataset.setRemark(remark);
        dataset.setCreator(StringUtils.hasText(creator) ? creator : "ai-tdc");
        datasetMapper.insert(dataset);
        return dataset;
    }

    /**
     * 向指定数据集追加多条数据行（contentJson 为 JSON 字符串）。
     */
    public void appendRecords(Long datasetId, List<String> contentJsonList) {
        for (String contentJson : contentJsonList) {
            if (!StringUtils.hasText(contentJson)) {
                continue;
            }
            SandboxRecord record = new SandboxRecord();
            record.setDatasetId(datasetId);
            record.setContentJson(contentJson.trim());
            recordMapper.insert(record);
        }
    }

    /**
     * 批量追加数据行（附件大表落库用）：500 条/批切分，避免单条 SQL 过大。
     */
    public void appendRecordsBatch(Long datasetId, List<String> contentJsonList) {
        List<String> pending = contentJsonList.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .toList();
        for (int from = 0; from < pending.size(); from += BATCH_SIZE) {
            recordMapper.insertBatch(datasetId,
                    pending.subList(from, Math.min(from + BATCH_SIZE, pending.size())));
        }
    }

    /**
     * 查询全部数据集。
     */
    public List<SandboxDataset> listDatasets() {
        return datasetMapper.selectAll();
    }

    /**
     * 按名称查询数据集。
     */
    public SandboxDataset findDataset(String name) {
        return datasetMapper.selectByName(name.trim());
    }

    /**
     * 按 ID 查询数据集。
     */
    public SandboxDataset findDatasetById(Long datasetId) {
        return datasetId == null ? null : datasetMapper.selectById(datasetId);
    }

    /**
     * 查询某数据集下全部数据行。
     */
    public List<SandboxRecord> listRecords(Long datasetId) {
        if (datasetId == null) {
            return new ArrayList<>();
        }
        return recordMapper.selectByDatasetId(datasetId);
    }

    /**
     * 删除数据集（含其全部数据行）。
     */
    public boolean deleteDataset(Long datasetId) {
        if (datasetId == null) {
            return false;
        }
        recordMapper.deleteByDatasetId(datasetId);
        return datasetMapper.softDelete(datasetId) > 0;
    }
}