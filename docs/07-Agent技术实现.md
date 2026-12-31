# Agent 技术实现

```mermaid
sequenceDiagram
    participant User as 用户
    participant Agent as AgentService
    participant Model as Spring AI ChatModel
    participant Guard as 工具守卫
    participant Service as Java 业务服务
    User->>Agent: 问题与本轮操作授权
    Agent->>Model: System Prompt 和本轮白名单
    loop 受限工具循环
        Model-->>Agent: Tool Calls
        Agent->>Guard: 受控执行
        Guard->>Guard: 按租户写入审计并设置超时
        Guard->>Service: 验证后调用业务
        Service-->>Guard: 业务结果
        Guard-->>Agent: 结构化结果与审计
        Agent->>Model: 带工具消息的上下文
    end
    Model-->>Agent: 回答和 Token 用量
    Agent-->>User: 回答、来源、工单编号、执行记录
```

`SupportTools` 注册八项基础 Java 工具和一项审批建议工具。订单、物流和退款规则来自 MySQL。历史与建单/分配复用工单应用服务，知识检索复用 RAG，通知通过 Outbox 写入工单所有者的站内收件箱。

| 工具 | 运行约束 |
| --- | --- |
| queryOrder、queryLogistics | 租户过滤，客户限本人订单 |
| searchKnowledge | 租户和角色可见版本过滤 |
| queryHistoryTicket | 客户查询本人，客服须有工单处理权限 |
| createTicket | 需要本轮授权，Agent 运行 ID 作为幂等键 |
| assignTicket、notifyUser | 需要本轮员工操作授权及业务权限 |
| queryRefundPolicy | 企业政策只读 |
| proposeAction | 需当轮授权，提交人工审批请求 |

真实模型模式使用 Spring AI 1.1.8 的 `ToolCallingManager`。关闭模型的内嵌自动执行，调用前检查工具名称白名单、当前预算和参数，调用后将结果反馈给模型。单轮最多 8 次工具调用，每次限时 8 秒，最多 6 次模型请求。超时明确提示核对业务状态。

可信身份通过 ToolContext 由服务端注入。工具日志先记录开始，再写入成功、拒绝或超时及耗时。订单号掩码，自由文本只记录长度，工具审计按租户、发起人和运行 ID 查询。业务层继续验证租户、所有权、权限与状态。文档内容只作为证据传递。

MOCK 由可重复的演示路由决定工具顺序，同样执行真实 Java 工具。两个演示租户都使用订单 `10086`，但具有独立的订单、物流和政策。此数据用于验证授权和业务闭环。

会话流式场景通过 Spring AI `ChatModel.stream` 获取模型增量，聚合一个模型轮次后再执行工具，并把工具结果加入下一轮。前端分开显示正文增量、工具状态、知识来源和工单链接。用户断开浏览器连接后，已开始的服务端操作仍按业务事务完成并保存相应记录。

实现依据见 [Spring AI Tool Calling 文档](https://docs.spring.io/spring-ai/reference/1.1/api/tools.html)。
