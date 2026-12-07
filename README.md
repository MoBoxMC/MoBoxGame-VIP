# MoBoxGame-VIP

MoBoxGame 系列 Spigot 服务器的 VIP 管理插件，用于维护多个 VIP 等级的独立到期时间、LuckPerms 权限组、加成倍率和每日奖励。

## 兼容性

- Spigot 1.8.8
- Java 8 运行环境
- MySQL
- LuckPerms 5.x
- 需要同时安装共享插件 `MoBoxGame-Lib-Spigot`
- 不使用 Redis

VIP 只维护业务数据，权限组由 LuckPerms 提供。插件不会直接修改 LuckPerms 数据库表。

## 安装

1. 将 `MoBoxGame-Lib-Spigot` 共享插件放入 Spigot 的 `plugins` 目录。
2. 将 `MoBoxGame-VIP.jar` 放入同一个 `plugins` 目录。
3. 安装并启用 LuckPerms。
4. 启动一次服务器，生成 `plugins/MoBoxGame-VIP/` 配置目录。
5. 修改 `plugins/MoBoxGame-VIP/mysql.yml` 中的数据库连接。
6. 重启服务器。
7. 确认 MySQL 中已创建 VIP 数据表，或由管理员手动执行插件目录中的建表脚本。

升级旧版本时，插件会把原有单等级 VIP 数据自动迁移到 `mg_vip_grant` 多等级授予表，并保留 `mg_player_profile` 中的旧 VIP 字段作为兼容镜像。

生产环境建议使用独立的 MySQL 最小权限账号，并妥善保护 `mysql.yml` 中的密码。

## LuckPerms 组准备

VIP 默认使用以下组：

| VIP 等级 | 默认 LuckPerms 组 |
|---|---|
| 非 VIP / 已过期 | `default` |
| 青铜 VIP | `vip_bronze` |
| 白银 VIP | `vip_silver` |
| 黄金 VIP | `vip_gold` |

请先在 LuckPerms 中创建 `vip_bronze`、`vip_silver`、`vip_gold`。默认组可以在 `config.yml` 的 `luckperms.default-group` 中修改。

建议给各 VIP 组授予：

| 组 | 建议权限 |
|---|---|
| `vip_bronze` | `moboxgame.vip.bronze`、`moboxgame.vip.priority` |
| `vip_silver` | `moboxgame.vip.silver`、`moboxgame.vip.priority`、`moboxgame.vip.joinfull` |
| `vip_gold` | `moboxgame.vip.gold`、`moboxgame.vip.priority`、`moboxgame.vip.joinfull` |

同步规则：

- 同一玩家可以同时拥有多个不同 VIP 等级，每个等级独立计算到期时间。
- 当前生效等级为“仍然有效且等级最高者”；多个同级记录不会重复创建，同级延长时取到期最晚时间。
- 最高等级到期后，会自动回退到仍在有效期内的次高等级，并同步对应 LuckPerms 组。
- 所有等级都过期或被撤销后，玩家回到 `luckperms.default-group`。
- 玩家加入服务器、在线到期、管理员修改或执行 `/vipadmin reload` 后会重新同步。
- 玩家没有有效 VIP 时不显示加入提示。
- 满房加入和优先队列最终仍以 LuckPerms 权限节点为准。

## VIP 等级与到期配置

等级、倍率、LuckPerms 组、优先队列等级和每日奖励在 `plugins/MoBoxGame-VIP/vip.yml` 中维护。

多等级规则：

- 不同等级互不吞并，可以同时有效。
- 当前生效等级只由仍有效的最高等级决定。
- 同级再次授予时，从“当前时间与已有到期时间较晚者”开始增加时长。
- 同级授予不会创建重复等级记录，而是延长该等级的唯一记录。
- `/vip` 会显示当前生效等级，并额外列出全部有效 VIP 记录。

示例：

```yaml
config-version: 2

levels:
  1:
    key: "bronze"
    display-name: "&6青铜会员"
    group: "vip_bronze"
    multiplier: 1.10
    queue-priority: 10
    permission: "moboxgame.vip.bronze"
    join-full: false
    daily:
      key: "bronze_daily"
      commands:
        - "give {player} minecraft:diamond 1"
      messages:
        - "&a已领取青铜会员每日奖励：钻石 x1"
```

主要字段：

| 字段 | 说明 |
|---|---|
| `key` | 等级内部键名 |
| `display-name` | 玩家看到的等级名称，支持 `&` 颜色代码 |
| `group` | 该等级使用的 LuckPerms 组 |
| `multiplier` | 业务加成倍率，不能小于 `1.0` |
| `queue-priority` | 优先队列等级，数值越大优先级越高 |
| `permission` | 推荐权限节点 |
| `join-full` | 是否直接允许满房加入 |
| `daily.key` | 每日奖励幂等键 |
| `daily.commands` | 领取后由控制台执行的命令 |
| `daily.messages` | 领取后发送给玩家的消息 |

每日奖励占位符：

- `{player}`：玩家名
- `{uuid}`：玩家 UUID
- `{level}`：VIP 等级
- `{display_name}`：VIP 显示名称
- `{reward_key}`：奖励键
- `{date}`：领取日期

到期检查在 `config.yml` 中配置：

```yaml
expiry:
  check-interval-seconds: 60
  notify-player: true
```

- `check-interval-seconds`：检查在线玩家是否到期的周期，单位秒。
- `notify-player`：玩家在线到期时是否发送提示。
- 到期时间以 MySQL 中保存的时间为准。
- 玩家离线期间到期，会在下次加入时降级。

## 每日奖励配置

`config.yml` 中：

```yaml
daily-reward:
  enabled: true
  time-zone: "Asia/Shanghai"
  reset-hour: 0

join:
  auto-claim-daily-reward: false
```

- `enabled`：是否启用每日奖励。
- `time-zone`：每日重置使用的时区。
- `reset-hour`：每日重置小时，`0-23`。
- `auto-claim-daily-reward`：玩家加入时是否自动领取，默认关闭。
- 玩家也可以手动执行 `/vip reward`。
- 每个玩家每天只能成功领取一次。

## 命令

| 命令 | 说明 | 权限 |
|---|---|---|
| `/vip` | 查看 VIP 状态 | `moboxgame.vip.use` |
| `/vip help` | 查看玩家帮助 | `moboxgame.vip.use` |
| `/vip reward` | 领取每日奖励 | `moboxgame.vip.use` |
| `/vipinfo` | `/vip` 的别名 | `moboxgame.vip.use` |
| `/vipadmin info <玩家或UUID>` | 查询 VIP 数据 | `moboxgame.vip.admin` |
| `/vipadmin grant <玩家或UUID> <等级> <时间> [来源]` | 授予或延长指定等级 | `moboxgame.vip.admin` |
| `/vipadmin set <玩家或UUID> <等级> <到期时间戳> [来源]` | 设置指定等级到期时间 | `moboxgame.vip.admin` |
| `/vipadmin extend <玩家或UUID> <时间> [来源]` | 延长当前生效等级 | `moboxgame.vip.admin` |
| `/vipadmin revoke <玩家或UUID> [等级] [来源]` | 撤销当前 VIP；指定等级时只撤销该等级 | `moboxgame.vip.admin` |
| `/vipadmin reload` | 重载 VIP 配置 | `moboxgame.vip.admin` |
| `/vipa` | `/vipadmin` 的别名 | `moboxgame.vip.admin` |

时间示例：`30d`、`12h`、`30m`、`1y30d`。`grant` 对同级 VIP 会延长，不会吞并其他等级；`extend` 只延长当前生效等级。

管理命令同时兼容过渡权限 `moboxgame.admin.vip`。

## 权限

| 权限 | 说明 | 默认 |
|---|---|---|
| `moboxgame.vip.use` | 使用 `/vip` | `true` |
| `moboxgame.vip.bronze` | 青铜 VIP 推荐权限 | `false` |
| `moboxgame.vip.silver` | 白银 VIP 推荐权限 | `false` |
| `moboxgame.vip.gold` | 黄金 VIP 推荐权限 | `false` |
| `moboxgame.vip.joinfull` | 满房加入 | `false` |
| `moboxgame.vip.priority` | VIP 优先队列 | `false` |
| `moboxgame.vip.admin` | 使用 `/vipadmin` | `op` |
| `moboxgame.admin.vip` | 管理权限过渡兼容别名 | `false` |

`moboxgame.admin.vip` 只用于旧配置过渡，新配置应使用 `moboxgame.vip.admin`。

## 常见问题

### 玩家同时有多个 VIP，当前显示哪个等级

当前生效等级为仍然有效且等级最高的记录。最高等级到期后会自动回退到剩余有效等级中最高者；`/vip` 会列出全部有效记录。

### 玩家已经是 VIP，但 LuckPerms 组没有变化

检查：

1. LuckPerms 是否已启用。
2. `vip.yml` 中的组名是否已在 LuckPerms 中创建。
3. `config.yml` 中 `luckperms.enabled` 是否为 `true`。
4. 执行 `/vipadmin reload` 或让玩家重新加入。
5. 查看服务器控制台是否有 LuckPerms 同步错误。

### VIP 到期后没有降级

检查 `luckperms.default-group` 是否存在，并确认 LuckPerms 可用。在线玩家到期会在检查周期后同步，离线玩家会在下次加入时同步。

### 玩家无法领取每日奖励

检查：

1. 玩家当前 VIP 是否有效。
2. `daily-reward.enabled` 是否为 `true`。
3. 对应等级的 `daily.commands` 或 `daily.messages` 是否已配置。
4. 当天是否已经领取过。
5. 时区和重置小时是否符合运营安排。

### 满房玩家无法加入

检查：

1. LuckPerms 是否给对应 VIP 组授予了 `moboxgame.vip.joinfull`。
2. `vip.yml` 中对应等级的 `join-full` 是否符合预期。
3. 代理层是否已接入该权限节点。VIP 插件只提供数据和权限能力，不负责代理排队。

### 修改 MySQL 配置后没有生效

MySQL 地址、账号、数据库名、表前缀和连接池参数需要重启服务器后生效。

### 配置文件版本提示不兼容

当前 VIP 配置版本为 `2`。插件会自动迁移旧版已知配置键，不要手动把 `config-version` 改回 `1`。

### 启动时提示缺少 MoBoxGame-Lib

请安装共享插件 `MoBoxGame-Lib-Spigot`。
