# docs：设计合同与运行手册

| 文档 | 回答什么问题 | 状态 |
| --- | --- | --- |
| [architecture.md](architecture.md) | 系统怎么组织、一次请求走哪条路 | 骨架版（随模块补充） |
| [api-contract.md](api-contract.md) | 前后端怎样交互、何时被拒绝 | 已登记 health/ready；业务接口随实现登记 |
| [data-dictionary.md](data-dictionary.md) | 数据怎么存、约束是什么 | 已登记 V1 基线表 |
| [state-and-quantity.md](state-and-quantity.md) | 状态怎么迁移、数量怎么算 | 规则已定；实现随模块勾选 |
| [permissions.md](permissions.md) | 谁能对什么做什么、能看哪些字段 | 角色矩阵已定；实现随模块勾选 |
| [feature-status.md](feature-status.md) | 当前版本实际做到了哪里 | 每版本更新 |
| [operations.md](operations.md) | 怎么配置、启动、备份、恢复 | 配置与流程已定；实测记录随交付补 |
| [traceability.csv](traceability.csv) | 需求→接口→实现→测试→结果 | 不预填通过 |
| [decisions/](decisions/) | 有取舍的设计决定 | ADR-0001 技术选型 |

设计可以合并，内容不能省略；PRD 讲"要做什么"（见根目录 PRD-factory.md），这里讲"怎么组织、怎么验证"。
