package com.reservoir.domain.ai.adapter.gateway;

import java.util.List;
import java.util.Map;

/**
 * 大模型对话网关端口：只负责“把消息发给模型，拿回一条 message”，
 * 具体 HTTP 适配实现放在 infrastructure 层，应用层仅依赖本接口。
 */
public interface ChatCompletionGateway {

    /**
     * 发起一次对话补全。
     *
     * @param messages OpenAI 兼容的消息数组，可能含 user/assistant/system/tool
     * @param tools    函数声明；为空表示不启用 function calling
     * @return 模型返回的 message 对象（可能含 tool_calls）；不可用时返回 null
     */
    Map<String, Object> complete(List<Map<String, Object>> messages, Map<String, Object> tools);
}
