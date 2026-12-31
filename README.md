# HelpFlow · 智能客服与工单协同平台

客户询问「订单到哪了」，助手可以查询物流并引用售后规则。遇到需要人工判断的退款申请，客服可接管会话、创建工单并发起审批。客户可以继续跟踪处理进度，管理员可以查看响应时长和超时工单。

**Java 21 · Spring Boot · Spring AI · MyBatis-Plus · MySQL · Redis · Elasticsearch · RocketMQ · Vue 3 · TypeScript**

![工单管理列表，按状态、优先级和 SLA 筛选待处理工单](docs/images/tickets.png)

截图取自本地 MOCK 演示环境，使用合成订单和工单。退款、赔偿与取消只写入模拟账本。

## 从咨询到关单

| 环节 | 实现 | 代码入口 |
| --- | --- | --- |
| 查知识 | 异步解析文档，使用 BM25 和向量检索双路召回，通过 RRF 合并排序并核对引用 | [知识库](backend/src/main/java/com/helpflow/knowledge) · [RAG 设计](docs/06-RAG技术实现.md) |
| 调工具 | Spring AI 连接订单、物流与工单服务，校验租户、客户归属和当轮授权 | [Agent](backend/src/main/java/com/helpflow/agent) · [权限设计](docs/08-权限与安全设计.md) |
| 转人工 | 工单状态机控制流转，审批结合行锁、幂等键和审计记录处理重复提交 | [工单](backend/src/main/java/com/helpflow/ticket) · [审批](backend/src/main/java/com/helpflow/workflow) |
| 发通知 | 将 Outbox 事件与业务变更放进同一事务，异步投递至 RocketMQ，消费端去重 | [通知](backend/src/main/java/com/helpflow/notification) · [技术难点](docs/13-技术难点与解决方案.md) |

<details>
<summary>查看近 30 天运营分析，包括首次响应、处理时长和超时工单</summary>

![本地演示数据的运营看板](docs/images/analytics.png)

</details>

## 本地启动

启动 Docker Desktop 或 Docker Engine 与 Compose v2，在 PowerShell 7 中执行。

```powershell
git clone https://github.com/xw66/HelpFlow.git
cd HelpFlow
./scripts/start.ps1
```

脚本在首次运行时根据 `.env.example` 生成本地配置，构建镜像并等待容器健康。默认入口为 [本地工作台](http://127.0.0.1:8088/)，接口入口为 [Swagger UI](http://127.0.0.1:8088/swagger-ui.html)，健康接口为 [Actuator](http://127.0.0.1:8088/actuator/health)。

```powershell
docker compose ps
docker compose logs --tail 100 backend
./scripts/stop.ps1
```

停止脚本保留数据卷。Compose 为本机开发和演示配置，入口监听回环地址。

## 演示账号

| 企业标识 | 企业 | 账号 |
| --- | --- | --- |
| `alpha` | 星澜零售 | `admin`、`agent`、`customer` |
| `beta` | 北辰软件 | `admin`、`agent`、`customer` |

初始密码取自本机 `.env` 中的 `DEMO_PASSWORD`。管理员登录后可管理本企业用户和角色权限。首次启动时应用在 MySQL 写入演示账号，重复启动保留数据库中的密码和权限设置。

两个企业各有待发货、运输中和已签收的演示订单，部分编号相同。客户可使用 [星澜零售登录](http://127.0.0.1:8088/login?tenant=alpha) 或 [北辰软件登录](http://127.0.0.1:8088/login?tenant=beta)，在「我的订单」和「帮助中心」自助查询。演示交互可从客户咨询开始，也可运行脚本验证检索、建单、审批和关闭。`MOCK` 模式明确标注。退款、赔偿和取消使用模拟账本。

```powershell
./scripts/demo.ps1
```

## 演示路线

1. 以 `customer` 登录，在「我的订单」选择订单，从帮助中心查询售后政策。
2. 以 `agent` 登录，在「工单管理」检查优先级和 SLA，接管会话并提交审批。
3. 以 `admin` 登录，在审批中心处理申请，打开「运营分析」选择近 30 天。详见 [演示脚本](docs/演示脚本.md)。

## 对话模型设置

使用企业管理员登录，在工作台侧栏打开「模型设置」。可选择阿里云百炼、DeepSeek、火山方舟、OpenAI 或 MOCK，也可选择「自定义 OpenAI 兼容 API」填写公网 HTTPS 地址和 API 密钥。支持获取供应商模型列表、手动输入模型 ID、测试对话，以及恢复部署默认配置。

阿里云百炼预设使用北京标准兼容地址，其他地域或工作空间地址可通过自定义接入。火山方舟预设使用按量付费地址，可手动填写推理接入点 ID。DeepSeek 使用标准对话模式，以兼容多轮工具调用。[百炼接口](https://help.aliyun.com/zh/model-studio/model-calling-in-sub-workspace) · [方舟接口](https://docs.volcengine.com/docs/ark/integrate-third-party-tools?lang=zh) · [DeepSeek 思考模式](https://api-docs.deepseek.com/guides/thinking_mode/) · [OpenAI 模型](https://developers.openai.com/api/docs/models/all)

保存设置后，当前企业的新请求会使用所选对话模型。API 密钥加密保存，界面仅显示是否已配置。同一地址切换模型时可留空沿用密钥。向量模型仍取部署配置，默认环境使用 MOCK 向量。部署可固定 `AI_SETTINGS_SECRET`，空值沿用 `JWT_SECRET`，已有加密配置时应保留原密钥。

## 源码构建

安装 Java 21、Maven 3.9 和 Node 22.12 或更新版本，在根目录执行：

```powershell
mvn -f backend/pom.xml clean verify
npm --prefix frontend ci
npm --prefix frontend run build
```

## 验收与评估

[本地评估记录](evaluation/results/latest.json) 使用 MOCK 模型、真实容器服务和固定样本。50 道知识检索题的 Recall@5 为 **90%**，30 道 Agent 题的工具参数正确率为 **100%**，工具调用成功率为 **93.33%**。其中包含对不存在订单的业务拒绝。指标定义和样本限制见 [评估报告](docs/12-性能测试报告.md)，这些数字不能用于推断商用模型表现。


安装 Chrome 并启动 Compose，再在 PowerShell 7 执行以下命令。

```powershell
./scripts/test-all.ps1
node evaluation/run.mjs
```

`./scripts/verify-clean.ps1 -Project helpflow-verify -Port 18088` 在独立项目中运行全量验收。使用新项目名可验证全新数据卷。验收报告区分本机链路、MOCK 评估和真实模型协议替身。

管理员在“知识库”上传 PDF、DOCX、TXT 或 Markdown，等待索引完成，再使用“检索测试”核验来源。默认 MOCK 模式在页面标注。配置实际模型和重建索引的步骤见 [RAG 技术实现](docs/06-RAG技术实现.md)。通过 PowerShell 7 运行 `./scripts/test-knowledge.ps1` 可复测文档与检索链路。

- [架构与开发顺序](docs/02-系统架构设计.md)
- [数据库 ER 图](docs/04-ER图.md)
- [核心业务流程](docs/05-核心业务流程.md)
- [Agent 技术实现](docs/07-Agent技术实现.md)
- [认证与权限](docs/08-权限与安全设计.md)
- [接口与响应格式](docs/09-接口文档.md)
- [部署与排查](docs/10-部署指南.md)
- [测试报告](docs/11-测试报告.md)
- [性能与评估报告](docs/12-性能测试报告.md)
- [演示步骤](docs/演示脚本.md)
- [开发进度](docs/PROGRESS.md)
- [P1 客户自助与运营](docs/P1-客户自助与运营.md)
