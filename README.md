# MoBoxGame-VIP

MoBoxGame Spigot VIP 数据、LuckPerms 组同步、加成倍率、满房加入与每日奖励插件。

## 目标版本

- Spigot 1.8.8
- Java 8 字节码
- MySQL 持久化，不使用 Redis
- LuckPerms 5.x API，不直接读写 LuckPerms 数据表
- 依赖工作区 `MoBoxGame-Lib` 的公共配置、消息和 Spigot 适配层

构建时会将 `MoBoxGame-Lib-Core`、`MoBoxGame-Lib-Spigot` 与 MySQL Connector/J 打入插件 JAR；
Spigot API 和 LuckPerms API 保持 provided，不重复打包。

## 已实现功能

- MySQL VIP 等级、到期时间、每日领取记录和审计日志。
- 玩家加入时加载 VIP 信息并同步 LuckPerms 主组与 VIP 继承组。
- LuckPerms 外部适配位于 `Integration` 包，权限节点常量为 `PermissionNodes`。
- 在线到期检查、离线下次登录降级、其他后端修改后的在线刷新。
- VIP 加成倍率、优先队列等级、满房加入能力查询。
- 每日奖励命令与消息，按配置时区和重置小时保证每日一次。
- `/vip`：查看状态、查看帮助、领取每日奖励。
- `/vipadmin`：查询、授予、设置、延长、撤销、重载。
- Bukkit ServicesManager 注册稳定 `VipApi`，供 Level、Lobby 和游戏插件调用。
- `config.yml`、`vip.yml`、`messages.yml`、`mysql.yml` 全部带中文注释。

## 配置迁移与构建

配置模板当前为 `config-version: 2`。插件启动时会自动把 v1 的已知小驼峰键迁移为短横线键，并保留注释和未知键。`config-version` 高于插件支持版本时拒绝启动。

工作区 Lib 已安装到 `.m2repo` 后执行：

```powershell
.\build.ps1
```

或：

```powershell
.\mvnw.cmd -B "-Dmaven.repo.local=D:\CodeX\Projects\MoBoxGames\.m2repo" clean verify
```

产物：

```text
target\MoBoxGame-VIP.jar
```

## 部署

1. 将 `target\MoBoxGame-VIP.jar` 放入 Spigot `plugins` 目录。
2. 安装 LuckPerms，并在 LuckPerms 中创建 `vip_bronze`、`vip_silver`、`vip_gold` 组。
3. 给 VIP 组按需授予：
   - `moboxgame.vip.bronze` / `moboxgame.vip.silver` / `moboxgame.vip.gold`
   - `moboxgame.vip.priority`
   - `moboxgame.vip.joinfull`（需要满房加入的等级）
4. 修改 `plugins\MoBoxGame-VIP\mysql.yml` 的数据库连接。
5. 启动服务器，插件默认自动创建 `mg_player_profile`、`mg_vip_daily_reward`、`mg_vip_audit_log`。
6. 生产环境建议关闭 `auto-create-tables`，由 DBA 执行 `moboxgame/vip/schema.sql`。

数据库密码不要提交到 Git；生产环境请使用独立最小权限账号。

## 权限节点

| 权限 | 说明 | 默认 |
|---|---|---|
| `moboxgame.vip.use` | 使用 `/vip` | true |
| `moboxgame.vip.bronze` | 青铜 VIP 推荐节点 | false |
| `moboxgame.vip.silver` | 白银 VIP 推荐节点 | false |
| `moboxgame.vip.gold` | 黄金 VIP 推荐节点 | false |
| `moboxgame.vip.priority` | VIP 优先队列 | false |
| `moboxgame.vip.joinfull` | 满房加入 | false |
| `moboxgame.vip.admin` | `/vipadmin` 管理主节点 | op |
| `moboxgame.admin.vip` | 过渡兼容别名 | false |

## 公共 API

其他 Spigot 插件通过服务管理器获取：

```java
VipApi vipApi = VipApiProvider.get();
if (vipApi != null) {
    double multiplier = vipApi.getMultiplier(player.getUniqueId());
    boolean canJoinFull = vipApi.hasJoinFull(player.getUniqueId());
}
```

其他插件应在自己的 `plugin.yml` 增加 `depend: [MoBoxGame-VIP]`，确保运行时可访问 API 类。

Maven 构建可依赖：

```xml
<dependency>
    <groupId>org.moboxmc</groupId>
    <artifactId>MoBoxGame-VIP</artifactId>
    <version>0.1.0</version>
    <scope>provided</scope>
</dependency>
```

API 只读取内存缓存，不要求调用方在主线程查询 MySQL。写操作返回 `CompletableFuture`。

## 文档

- 总体规划：`../Plan/总体开发规划.md`
- 本插件开发文档：`../Plan/MoBoxGame-VIP-开发文档.md`
## GitHub Actions 自动构建

- push / pull request：自动执行 Maven 构建和测试。
- 推送 `v*` 标签：自动构建并创建 GitHub Release，附加 JAR 和 SHA256SUMS.txt。

