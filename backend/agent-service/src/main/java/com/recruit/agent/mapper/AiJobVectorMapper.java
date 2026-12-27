package com.recruit.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.agent.entity.AiJobVector;
import org.apache.ibatis.annotations.Insert;

public interface AiJobVectorMapper extends BaseMapper<AiJobVector> {

    /** 按岗位 ID 覆盖写入：岗位文本或模型变了就整个换掉 */
    @Insert("INSERT INTO ai_job_vector (job_id, model, text_hash, dimensions, vector) "
            + "VALUES (#{jobId}, #{model}, #{textHash}, #{dimensions}, #{vector}) "
            + "ON DUPLICATE KEY UPDATE model = #{model}, text_hash = #{textHash}, dimensions = #{dimensions}, vector = #{vector}")
    int upsert(AiJobVector vector);
}
