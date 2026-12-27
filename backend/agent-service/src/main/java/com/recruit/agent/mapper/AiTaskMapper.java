package com.recruit.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.agent.entity.AiTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

public interface AiTaskMapper extends BaseMapper<AiTask> {

    /**
     * 把一条待执行的任务改成执行中。只有 status 仍是 PENDING 时才会生效（影响行数为 1），
     * 所以工作线程和轮询同时来领同一个任务时，只有一个能领到。
     */
    @Update("UPDATE ai_task SET status = 'RUNNING', started_at = NOW() WHERE id = #{id} AND status = 'PENDING'")
    int claim(@Param("id") Long id);

    @Select("SELECT id FROM ai_task WHERE status = 'PENDING' AND next_run_at <= NOW() ORDER BY id LIMIT #{limit}")
    List<Long> dueIds(@Param("limit") int limit);

    /** 执行了太久没有结束的任务：执行它的线程多半已经不在了（服务重启或崩溃），重新排队 */
    @Update("UPDATE ai_task SET status = 'PENDING', next_run_at = NOW(), attempts = attempts + 1, "
            + "error = '执行超时，重新排队' WHERE status = 'RUNNING' AND started_at < #{staleBefore}")
    int requeueStale(@Param("staleBefore") LocalDateTime staleBefore);
}
