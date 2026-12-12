package com.reservoir.application.gateway;

import java.util.List;
import java.util.Map;

/**
 * 大模型对话网关：只负责"把消息发给模型，拿回一条 message"，不关心消息从哪来、往哪去。
 *
 * <p>抽成接口的理由是 function calling 的循环（取数→回灌→再问）是提问逻辑的核心，
 * 也是最容易出错的地方（漏压 assistant 消息、轮次失控、调用 id 对不上），
 * 但真实模型调用要网络与密钥。<b>把模型放在接口后面，循环本身就能离线测</b>，
 * 而不必等到部署之后靠肉眼观察。</p>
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
