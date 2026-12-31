# RAG 技术实现

```mermaid
flowchart LR
    A[上传文件] --> B[(MySQL 待处理版本)]
    B --> C[领取任务]
    C --> D[解析与清洗]
    D --> E[保留页码或章节并切片]
    E --> F[Embedding]
    F --> G[(Elasticsearch)]
    G --> H[发布已索引版本]
    Q[用户问题] --> L[租户及已发布版本过滤]
    L --> K[BM25]
    L --> V[向量近邻]
    K --> R[RRF]
    V --> R
    R --> I[引用核验与回答]
```

## 解析与发布

`KnowledgeDocuments` 将文档和文件字节与 Outbox 事件同时写入 MySQL。RocketMQ 消费者根据事件 ID 读取待处理版本，以处理令牌及续租保护异步发布。PDFBox 提取 PDF 文本层与页码，POI 读取 DOCX 段落和表格，TXT 与 Markdown 要求 UTF-8，Markdown 按标题保存章节。上传上限 10 MB，单份 PDF 最多 200 页，可索引文本最多 40 万字符及 1200 个切片。只有图片的扫描件需要先 OCR。

`DocumentChunker` 按 Unicode 码点切片。默认长度 700，重叠 100，修改 `KNOWLEDGE_CHUNK_SIZE` 和 `KNOWLEDGE_CHUNK_OVERLAP` 后对既有文档重建索引。新版本完成前，旧版本保持发布。切片写入 Elasticsearch 后才在 MySQL 提交切片和发布指针。失败记录可重试，重建创建新版本。删除或替换后，旧索引记录通过发布令牌从可检索范围剔除。

## 混合检索与引用

应用为每次查询从 MySQL 获取本租户当前可见版本。客户只有客户可见资料。Elasticsearch 两路查询都带租户及版本代次过滤。BM25 使用 `cjk` 分析器，向量通道使用 Elasticsearch kNN 和余弦相似度。当前向量相似度门槛为 0.30，两路最多各召回 30 个候选。RRF 对每条候选在各路的排名累加 `1 / (60 + rank)`。接口返回的分数是融合排序分数。

`Reranker` 提供可插拔接口。未部署模型时页面显示“重排序未启用”。回答只接收服务端构造的证据片段，提示词把文档当作不可信内容。RAG 模型调用不注册工具，响应中的引用编号必须匹配本次检索来源。没有有效来源时直接给出无法确认的提示。

## 模型运行模式

`MOCK` 以确定性的 Unicode 特征向量测试真实索引和检索，回答显示命中摘录，Token 字段为空。该结果用于演示管道。

`OPENAI` 用 Spring AI 1.1.8 调用兼容的对话及 Embedding API。设置 `AI_PROVIDER`、`AI_BASE_URL`、`AI_API_KEY`、`AI_CHAT_MODEL`、`AI_EMBEDDING_MODEL`、`AI_TIMEOUT` 与 `AI_MAX_TOKENS`。服务支持带 `/v1` 或未带该后缀的基础地址。切换 Embedding 提供商或模型后，请重建知识索引。索引名与向量配置关联，确保查询向量与索引使用同一模型空间。容器日志记录异常类型，避免输出文档内容和凭据。

Maven 协议测试使用本地 OpenAI 兼容替身覆盖路径、认证头、向量顺序、回答与 Token 元数据。商业模型联调需配置可用凭据。实现依据见 [Spring AI 对话文档](https://docs.spring.io/spring-ai/reference/1.1/api/chat/openai-chat.html)、[Spring AI 向量文档](https://docs.spring.io/spring-ai/reference/1.1/api/embeddings/openai-embeddings.html) 与 [Elasticsearch kNN 文档](https://www.elastic.co/guide/en/elasticsearch/reference/8.19/knn-search.html)。
