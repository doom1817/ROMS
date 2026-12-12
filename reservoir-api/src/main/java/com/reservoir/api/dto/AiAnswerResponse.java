package com.reservoir.api.dto;

import java.util.List;

/**
 * 智能问答响应。
 *
 * @param answer          回答正文；不可信或降级时为明确的提示语，不会是空串
 * @param calledFunctions 本次实际调用的数据函数名，界面上展示成"依据"，
 *                        让用户知道这个答案查了哪些数据，而不是凭空生成
 * @param degradedReason  非空表示走了降级或答案被拦截，便于前端区分"正常回答"与"没查到"
 * @author kdoom
 */
public record AiAnswerResponse(
        String answer,
        List<String> calledFunctions,
        String degradedReason) {
}
