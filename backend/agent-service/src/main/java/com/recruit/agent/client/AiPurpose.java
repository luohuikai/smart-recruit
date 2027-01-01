package com.recruit.agent.client;

/**
 * 智能体的用途，以及各自的采样温度。
 *
 * <p>温度按用途设置，而不是所有调用共用一个值：
 * <ul>
 *   <li>打分类用途（匹配、评价）用低温——同一份简历、同一段对话反复计算，结果应该稳定，
 *       否则 HR 两次看到的分数会忽高忽低，分数就没有参考价值；</li>
 *   <li>生成类用途（出题）用较高的温度——题目需要有多样性，每次生成的侧重点可以不同；
 *       面试官的对话也要像人说话，但决定“追问还是下一题”应当稳定，所以取中间值；</li>
 *   <li>解析、推荐是抽取和归纳，不需要发散，同样用低温。</li>
 * </ul>
 *
 * <p>每个常量就是一个智能体：有自己的角色提示词（在 {@code AiService} 里）、自己的输入输出和降级规则。
 * {@link #label()} 是页面上显示的名字，调用日志（{@code ai_call_log.purpose}）按它区分是哪个智能体调用的。
 */
public enum AiPurpose {

    /** 简历解析：从简历原文抽取结构化信息 */
    PARSE_RESUME(0.1, "简历解析"),
    /** 简历与岗位的匹配打分 */
    MATCH(0.2, "人岗匹配"),
    /** 岗位推荐：为候选人挑选并排序岗位 */
    RECOMMEND(0.3, "岗位推荐"),
    /** 生成面试题 */
    QUESTIONS(0.7, "面试出题"),
    /** AI 面试官：候选人作答后决定追问、下一题还是结束，并说出面试官的下一句话 */
    INTERVIEW_CHAT(0.6, "AI 面试官"),
    /** 面试评价打分 */
    EVALUATE(0.2, "面试评价"),
    /**
     * 面试复核：拿着评价去核对问答记录和简历，指出对不上的地方，只给 HR 提建议、不改分。
     * 是判断而不是生成，用低温
     */
    INTERVIEW_REVIEW(0.2, "面试复核"),
    /** 智能助手的第一步：判断回答用户这句话需不需要查平台里的数据、用哪个查询。是判断而不是生成，用低温 */
    ASSISTANT_ROUTE(0.1, "助手选择数据查询"),
    /** 智能助手的回答：要像人说话、口语化，温度取中间值 */
    ASSISTANT_ANSWER(0.6, "智能助手回答"),
    /** 把 HR 填的岗位内容整理成岗位介绍：是归纳而不是照抄，但条目要稳定，温度取中间值 */
    JOB_DETAIL(0.5, "岗位介绍");

    private final double temperature;
    private final String label;

    AiPurpose(double temperature, String label) {
        this.temperature = temperature;
        this.label = label;
    }

    public double temperature() {
        return temperature;
    }

    public String label() {
        return label;
    }
}
