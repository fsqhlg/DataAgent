<div align="center">
  <p>中文 | <a href="./README-en.md">English</a></p>
  <h1>Spring AI Alibaba DataAgent</h1>
  <p>
    <strong>基于 <a href="https://github.com/alibaba/spring-ai-alibaba" target="_blank">Spring AI Alibaba</a> 的企业级智能数据分析师</strong>
  </p>
  <p>
     Text-to-SQL | Python 深度分析 | 智能报告 | MCP 服务器 | RAG 增强
  </p>

  <p>
    <a href="https://github.com/alibaba/spring-ai-alibaba"><img src="https://img.shields.io/badge/Spring%20AI%20Alibaba-1.1.2.2-blue" alt="Spring AI Alibaba"></a>
    <img src="https://img.shields.io/badge/Spring%20Boot-3.4.8+-green" alt="Spring Boot">
    <img src="https://img.shields.io/badge/Java-17+-orange" alt="Java">
    <img src="https://img.shields.io/badge/License-Apache%202.0-red" alt="License">
    <a href="https://deepwiki.com/spring-ai-alibaba/DataAgent"><img src="https://deepwiki.com/badge.svg" alt="Ask DeepWiki"></a>
    <a href="https://github.com/fsqhlg/DataAgent/actions/workflows/sql-guard-tests.yml"><img src="https://github.com/fsqhlg/DataAgent/actions/workflows/sql-guard-tests.yml/badge.svg?branch=feat/sql-guard" alt="SQL Guard Tests"></a>
  </p>

   <p>
    <a href="#-项目简介">项目简介</a> • 
    <a href="#-核心特性">核心特性</a> • 
    <a href="#-快速开始">快速开始</a> • 
    <a href="#-文档导航">文档导航</a> • 
    <a href="#-加入社区--贡献">加入社区</a>
  </p>
</div>

<br/>

<div align="center">
    <img src="img/LOGO.png" alt="DataAgent" width="1807" style="border-radius: 10px; box-shadow: 0 4px 8px rgba(0,0,0,0.1);">
</div>

<br/>

> **分支说明**：本仓库是 [`spring-ai-alibaba/DataAgent`](https://github.com/spring-ai-alibaba/DataAgent) 的公开 fork；`main` 与上游保持一致，我的 SQL 安全网关改动在 [`feat/sql-guard`](https://github.com/fsqhlg/DataAgent/tree/feat/sql-guard) 分支，贡献说明见 [CONTRIBUTION.md](CONTRIBUTION.md)。

## 📖 项目简介

**DataAgent** 是一个基于 **Spring AI Alibaba Graph** 打造的企业级智能数据分析 Agent。它超越了传统的 Text-to-SQL 工具，进化为一个能够执行 **Python 深度分析**、生成 **多维度图表报告** 的 AI 智能数据分析师。

系统采用高度可扩展的架构设计，**全面兼容 OpenAI 接口规范**的对话模型与 Embedding 模型，并支持**灵活挂载任意向量数据库**。无论是私有化部署还是接入主流大模型服务（如 Qwen, Deepseek），都能轻松适配，为企业提供灵活、可控的数据洞察服务。

同时，本项目原生支持 **MCP (Model Context Protocol)**，可作为 MCP 服务器无缝集成到 Claude Desktop 等支持 MCP 的生态工具中。

## ✨ 核心特性

| 特性 | 说明 |
| :--- | :--- |
| **智能数据分析** | 基于 StateGraph 的 Text-to-SQL 转换，支持复杂的多表查询和多轮对话意图理解。 |
| **Python 深度分析** | 基于 Spring AI Alibaba Sandbox 在任务级容器中执行生成代码，支持 PEP 723 动态依赖、资源限制、失败重试与自动清理。 |
| **智能报告生成** | 分析结果自动汇总为包含 ECharts 图表的 HTML/Markdown 报告，所见即所得。 |
| **人工反馈机制** | 独创的 Human-in-the-loop 机制，支持用户在计划生成阶段进行干预和调整。 |
| **RAG 检索增强** | 集成向量数据库，支持对业务元数据、术语库的语义检索，提升 SQL生成准确率。 |
| **多模型调度** | 内置模型注册表，支持运行时动态切换不同的 LLM 和 Embedding 模型。 |
| **MCP 服务器** | 遵循 MCP 协议，支持作为 Tool Server 对外提供 NL2SQL 和 智能体管理能力。 |
| **API Key 管理** | 完善的 API Key 生命周期管理，支持细粒度的权限控制。 |

### SQL 安全网关（本分支改动）

> 把 LLM 生成 SQL 从“提示词软约束”补成“执行前确定性分级校验”：只对 `INTENT` 硬拦，`GENERATION`/`INVALID` 观测放行；先影子校准，再上线。

- **问题**：上游靠提示词要求只读 `SELECT`；默认业务库使用 root 账号、MySQL URL 带 `allowMultiQueries=true`；应用层没有语句类型校验。
- **做法**：基于 JSqlParser 5.4 解析 AST，按 `PASS/GENERATION/INVALID/INTENT` 四级输出判定与原因码；`INTENT` 在 `Mono` 外抛异常，不进重试；`GENERATION`/`INVALID` 只记录、放行。
- **证据**：34 条参数化校验用例 + 77 条回归评测 + 19 条节点用例；8/6/1 小评测正常 `0/8` 误报、恶意 `6/6` 拦截；冷 198ms / 热 7ms（小样本）；CI 130/130 通过。
- **边界**：只硬拦 `INTENT`；注释绕过、`GENERATION`/`INVALID` 不硬拦；v1 只覆盖 MySQL 与 `SqlExecuteNode`；只读账号兜底。

**我 vs 上游**：[贡献说明](CONTRIBUTION.md) ｜ [分支 diff](https://github.com/fsqhlg/DataAgent/compare/main...feat/sql-guard) ｜ [判定矩阵](docs/sql-guard.md) ｜ [标准用例](docs/sql-guard-cases.md) ｜ [审查记录](docs/review-log.md) ｜ [技术文章](docs/blog/2026-12-01-sql-guard.md)

## 🏗️ 项目结构

![dataagent-structure](img/dataagent-structure.png)


## 🚀 快速开始

> 详细的安装和配置指南请参考 [📑 快速开始文档](docs/QUICK_START.md)。

### 1. 准备环境
- JDK 17+
- MySQL 5.7+
- Node.js 22+
- pnpm 11+
- Docker（工作流需要执行 Python 步骤时必需）

### 2. 启动服务

```bash
# 1. 导入数据库
mysql -u root -p < data-agent-management/src/main/resources/sql/schema.sql

# 2. 启动后端
./mvnw -pl data-agent-management spring-boot:run

# 3. 在另一个终端启动前端
cd data-agent-frontend-nuxt
pnpm install && pnpm dev
```

### 3. 访问系统
打开浏览器访问 `http://localhost:3000`，开始创建您的第一个数据智能体！

## 📚 文档导航

| 文档 | 此文档包含的内容 |
| :--- | :--- |
| [快速开始](docs/QUICK_START.md) | 环境要求、数据库导入、基础配置、系统初体验 |
| [架构设计](docs/ARCHITECTURE.md) | 系统分层架构、StateGraph与工作流设计、核心模块时序图 |
| [开发者指南](docs/DEVELOPER_GUIDE.md) | 开发环境搭建、详细配置手册、代码规范、扩展开发(向量库/模型) |
| [高级功能](docs/ADVANCED_FEATURES.md) | API Key 调用、MCP 服务器配置、自定义混合检索策略、SAA Python 沙盒与动态依赖 |
| [SQL 安全网关](docs/sql-guard.md) | 判定矩阵、拦截边界、只读兜底、8/6/1 小评测与已知限制 |
| [知识配置最佳实践](docs/KNOWLEDGE_USAGE.md) | 语义模型，业务知识，智能体知识的解释和使用 |

## 🤝 加入社区 & 贡献

- **钉钉交流群**: `154405001431` ("DataAgent用户1群") 部分用户可能因为账号安全问题无法加入，条件允许的情况下可换账号申请。
- **贡献指南**: 欢迎社区贡献！请查阅 [开发者文档](docs/DEVELOPER_GUIDE.md) 了解如何提交 PR。
- **贡献规范**: 快速查看 [中文贡献说明](CONTRIBUTING-zh.md) 或 [English contribution guide](CONTRIBUTING-en.md) 了解提交流程与协作要求。

## 📄 许可证

本项目采用 Apache License 2.0 许可证。
## Star 历史

[![Star History Chart](https://star-history.dera.page/svg?repos=spring-ai-alibaba/DataAgent&type=Date)](https://star-history.dera.page/#spring-ai-alibaba/DataAgent&Date)

## 贡献者名单

<a href="https://github.com/spring-ai-alibaba/DataAgent/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=spring-ai-alibaba/DataAgent" />
</a>

---

<div align="center">
    Made with ❤️ by Spring AI Alibaba DataAgent Team
</div>
