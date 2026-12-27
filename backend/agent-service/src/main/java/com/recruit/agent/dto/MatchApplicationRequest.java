package com.recruit.agent.dto;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 投递后异步计算匹配分的任务输入。biz-service 在投递落库后把算分需要的材料一并交过来，
 * agent-service 因此不需要反过来查简历和岗位。
 *
 * @param applicationId 投递记录 ID，结果回写到这条记录
 * @param userId        投递的求职者，用于调用日志
 * @param appliedAt     这一轮投递的时间（精确到秒）。回写时原样带回，biz-service 用它判断结果是否已经过期：
 *                      求职者在任务算完之前撤回并重新投递的话，上一轮的分数不能覆盖这一轮
 * @param profile        候选人档案（简历解析并归一后的结果）。这里不传简历原文：原文只进解析环节
 * @param job           岗位信息（title / city / skills / description / requirements 等）
 */
public record MatchApplicationRequest(Long applicationId, Long userId, LocalDateTime appliedAt,
                                      Map<String, Object> profile, Map<String, Object> job) {
}
