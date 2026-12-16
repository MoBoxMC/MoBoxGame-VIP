# MoBoxGame-VIP

MoBoxGame 系列 Spigot 服务器的 VIP 管理插件，用于维护每个等级独立的剩余时长、当前生效等级、手动切换冷却、LuckPerms 权限组同步、加成倍率和每日奖励。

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

旧版本升级时，插件会把旧 `mg_player_profile` 单等级数据与 `mg_vip_grant` 多等级记录按剩余时长迁移到 `mg_vip_account` 和 `mg_vip_balance`。迁移只在玩家尚无新账户记录时执行，重复启动不会重复导入；旧表保留用于历史查询。

生产环境建议使用独立的 MySQL 最小权限账号，并妥善保护 `mysql.yml` 中的密码。

## LuckPerms 组准备

插件默认提供六档 VIP，但不会自动创建 LuckPerms 组。请先在 LuckPerms 中创建：

| 等级 | 显示名 | 默认 LuckPerms 组 | 默认颜色 |
|---|---|---|---|
| 1 | VIP | `vip` | 蓝色 `&9` |
| 2 | VIP+ | `vip_plus` | 金色 `&e` |
| 3 | SVIP | `svip` | 橙色 `&6` |
| 4 | SVIP+ | `svip_plus` | 蓝色 `&b` |
| 5 | MVP | `mvp` | 金色 `&e` |
| 6 | MVP+ | `mvp_plus` | 橙色 `&6` |
| 非 VIP / 无有效时长 | - | `default` | - |

颜色码与生产 LuckPerms 前缀一致。Spigot 1.8.8 中 `&e` 为浅金/黄色，`&6` 为深金/橙色，`&b` 为浅蓝。

第一版六个等级只保留等级、显示名、LuckPerms 组和后续扩展位。默认倍率全部为 `1.0`、优先队列为 `0`、不允许满房加入、每日奖励为空并关闭。

默认组可以在 `config.yml` 的 `luckperms.default-group` 中修改。

建议给各 VIP 组授予：

| 组 | 推荐权限 |
|---|---|
| `vip` | `moboxgame.vip.vip` |
| `vip_plus` | `moboxgame.vip.vip_plus` |
| `svip` | `moboxgame.vip.svip` |
| `svip_plus` | `moboxgame.vip.svip_plus` |
| `mvp` | `moboxgame.vip.mvp` |
| `mvp_plus` | `moboxgame.vip.mvp_plus` |

需要优先队列或满房加入时，再按运营方案额外授予 `moboxgame.vip.priority` 或 `moboxgame.vip.joinfull`。

### 六档权限继承

六档默认按以下父组关系逐级继承：

```text
mvp_plus -> mvp -> svip_plus -> svip -> vip_plus -> vip -> default
```

所有 VIP 档位都会逐级继承 `default` 普通玩家组的权限，`default` 不继承任何 VIP 组。高档组自动继承所有低级组及 `default` 的权限，不需要在多个组重复配置业务权限。VIP 插件只同步玩家当前生效组和主组，不会修改 LuckPerms 组之间的继承关系。

当前六档仅保留默认等级、显示名、LuckPerms 组和继承关系，具体业务权限节点暂未分配；后续由管理员按统一权限表配置，普通玩家通用权限授予 `default`，VIP 专属基础权限授予 `vip`，高档会自动继承。

## 剩余时长规则

- 每个玩家每个 VIP 等级独立保存剩余时长，单位毫秒；不再以绝对到期时间作为扣时依据。
- 时间只消耗当前生效等级。未生效等级的剩余时长保持冻结，直到被手动切换或因自动重选变为当前等级。
- 当前等级耗尽后若还有溢出时间，会先按等级从低到高依次扣除仍有余量的其他等级。
- 结算后若当前生效等级为空，会自动选择仍有余量且等级数字最高的 VIP 等级，不比较各等级剩余时长大小。
- 原本没有选中等级但账号已有余额时，会自动选择仍有余量的最高 VIP 等级，这段经过时间不会扣减尚未生效的余额。
- 全部等级余额为 0 时状态为无 VIP，LuckPerms 主组切回 `luckperms.default-group`。
- 自动选择与自动回退不写入手动切换时间，也不会重置或额外消耗手动切换冷却。
- 如果账号从未手动切换过，但当前生效等级并非仍有余量的最高 VIP 等级，插件会在加载或结算时自动将当前等级校正为最高可用等级；校正本身不扣余额、不占用切换冷却。已经手动切换且当前等级仍有余量时，保持玩家选择。

示例：同时拥有 3 天 VIP 与 7 天 SVIP，当前生效为 SVIP。

- 7 天后 SVIP 耗尽，VIP 的 3 天余额保留并自动成为当前生效。
- 若玩家离线 8 天，先扣完 7 天 SVIP，剩余 1 天溢出时间会优先扣除等级更低的 VIP，最终 VIP 剩余 2 天并成为当前生效等级。

### 手动切换与冷却

- 使用 `/vip switch <等级>` 手动切换当前生效等级。
- 目标等级必须拥有大于 0 的剩余时长；已经是当前等级时提示无需切换。
- 手动切换默认冷却 3600 秒，可在 `config.yml` 的 `switch-cooldown-seconds` 中调整；旧配置缺少该键时自动使用 3600 秒。
- 冷却中切换会提示剩余冷却时间。切换失败不会修改余额、当前生效等级或 LuckPerms 主组。
- 切换成功后立即更新当前生效等级、记录本次手动切换时间，并同步对应 LuckPerms 组。
- 自动回退、自动选择以及管理员撤销后的自动重选不受手动切换冷却限制。

### 授予、增加与撤销

- 向同一等级持续增加时长会累加到该等级余额，不影响其他等级。
- 当前没有生效等级时，首次授予会自动选择仍有余量的最高 VIP 等级。
- 撤销当前生效等级后，剩余等级会按“仍有余量的最高 VIP 等级”自动重选；撤销未生效等级不会改变当前等级。

## VIP 等级配置

等级、倍率、LuckPerms 组、优先队列等级和每日奖励在 `plugins/MoBoxGame-VIP/vip.yml` 中维护。

默认等级表：

| 等级 | `key` | `group` | `display-name` |
|---|---|---|---|
| 1 | `vip` | `vip` | `&9VIP` |
| 2 | `vip_plus` | `vip_plus` | `&eVIP+` |
| 3 | `svip` | `svip` | `&6SVIP` |
| 4 | `svip_plus` | `svip_plus` | `&bSVIP+` |
| 5 | `mvp` | `mvp` | `&eMVP` |
| 6 | `mvp_plus` | `mvp_plus` | `&6MVP+` |

单档配置示例：

```yaml
levels:
  1:
    key: "vip"
    display-name: "&9VIP"
    group: "vip"
    multiplier: 1.0
    queue-priority: 0
    permission: "moboxgame.vip.vip"
    join-full: false
    daily:
      key: "vip_daily"
      commands: []
      messages: []
```

主要字段：

| 字段 | 说明 |
|---|---|
| `key` | 等级内部键名 |
| `display-name` | 玩家看到的等级名称，支持 `&` 颜色代码 |
| `group` | 该等级使用的 LuckPerms 组 |
| `multiplier` | 业务加成倍率，不能小于 `1.0` |
| `queue-priority` | 优先队列等级，数值越大优先级越高；`0` 表示不提供优先队列 |
| `permission` | 推荐权限节点 |
| `join-full` | 是否直接允许满房加入 |
| `daily.key` | 每日奖励幂等键 |
| `daily.commands` | 领取后由控制台执行的命令；留空表示不执行 |
| `daily.messages` | 领取后发送给玩家的消息；留空表示不发送 |

每日奖励占位符：

- `{player}`：玩家名
- `{uuid}`：玩家 UUID
- `{level}`：VIP 等级
- `{display_name}`：VIP 显示名称
- `{reward_key}`：奖励键
- `{date}`：领取日期

结算与切换配置在 `config.yml` 中：

```yaml
switch-cooldown-seconds: 3600

expiry:
  check-interval-seconds: 60
  notify-player: true
```

- `switch-cooldown-seconds`：手动切换当前生效等级的冷却秒数，默认 `3600`。
- `check-interval-seconds`：在线玩家余额结算与跨服数据刷新周期，单位秒。
- `notify-player`：在线玩家当前等级耗尽并自动切换或回退时是否发送提示。
- 余额结算时间以 MySQL 中保存的 `last_accounted_at` 与余额为权威依据。
- 玩家离线期间经过的时间会在下次加载时按规则一次性结算，不会重复扣减。

## 每日奖励配置

`config.yml` 中：

```yaml
daily-reward:
  enabled: false
  time-zone: "Asia/Shanghai"
  reset-hour: 0

join:
  auto-claim-daily-reward: false
```

- `enabled`：是否启用每日奖励。默认关闭；在 `vip.yml` 填写对应等级的 `daily.commands` 或 `daily.messages` 后再开启。
- `time-zone`：每日重置使用的时区。
- `reset-hour`：每日重置小时，`0-23`。
- `auto-claim-daily-reward`：玩家加入时是否自动领取，默认关闭。
- 玩家也可以手动执行 `/vip reward`。
- 每个玩家每天只能成功领取一次。

## 命令

| 命令 | 说明 | 权限 |
|---|---|---|
| `/vip` | 查看当前生效等级、当前剩余时长、切换冷却和各等级余额 | `moboxgame.vip.use` |
| `/vip switch <等级>` | 手动切换当前生效等级 | `moboxgame.vip.use` |
| `/vip reward` | 领取每日奖励 | `moboxgame.vip.use` |
| `/vip help` | 查看玩家帮助 | `moboxgame.vip.use` |
| `/vipinfo` | `/vip` 的别名 | `moboxgame.vip.use` |
| `/vipadmin info <玩家或UUID>` | 查询 VIP 余额与当前生效等级 | `moboxgame.vip.admin` |
| `/vipadmin set <玩家或UUID> <等级> <剩余时长\|0> [来源]` | 将该等级剩余时长直接设置为指定值；`0` 表示清空该等级 | `moboxgame.vip.admin` |
| `/vipadmin add <玩家或UUID> <等级> <时长> [来源]` | 向指定等级增加剩余时长，不影响其他等级 | `moboxgame.vip.admin` |
| `/vipadmin grant <玩家或UUID> <等级> <时长> [来源]` | `add` 的兼容别名 | `moboxgame.vip.admin` |
| `/vipadmin extend <玩家或UUID> <时长> [来源]` | 延长当前生效等级的剩余时长 | `moboxgame.vip.admin` |
| `/vipadmin revoke <玩家或UUID> [等级] [来源]` | 撤销当前生效等级；指定等级时只撤销该等级 | `moboxgame.vip.admin` |
| `/vipadmin reload` | 重载 VIP 配置 | `moboxgame.vip.admin` |
| `/vipa` | `/vipadmin` 的别名 | `moboxgame.vip.admin` |

时间示例：`30d`、`12h`、`30m`、`1y30d`。`set` 的值是新的剩余时长而不是日期时间戳；`add` 与 `grant` 都表示累加。

管理命令同时兼容过渡权限 `moboxgame.admin.vip`。

## 权限

| 权限 | 说明 | 默认 |
|---|---|---|
| `moboxgame.vip.use` | 使用 `/vip` 与 `/vip switch` | `true` |
| `moboxgame.vip.vip` | 等级 1 VIP 推荐权限 | `false` |
| `moboxgame.vip.vip_plus` | 等级 2 VIP+ 推荐权限 | `false` |
| `moboxgame.vip.svip` | 等级 3 SVIP 推荐权限 | `false` |
| `moboxgame.vip.svip_plus` | 等级 4 SVIP+ 推荐权限 | `false` |
| `moboxgame.vip.mvp` | 等级 5 MVP 推荐权限 | `false` |
| `moboxgame.vip.mvp_plus` | 等级 6 MVP+ 推荐权限 | `false` |
| `moboxgame.vip.joinfull` | 满房加入 | `false` |
| `moboxgame.vip.priority` | VIP 优先队列 | `false` |
| `moboxgame.vip.admin` | 使用 `/vipadmin` | `op` |
| `moboxgame.admin.vip` | 管理权限过渡兼容别名 | `false` |
| `moboxgame.vip.bronze` | 旧版青铜节点兼容别名，对应 VIP | `false` |
| `moboxgame.vip.silver` | 旧版白银节点兼容别名，对应 VIP+ | `false` |
| `moboxgame.vip.gold` | 旧版黄金节点兼容别名，对应 SVIP | `false` |

`moboxgame.admin.vip` 只用于旧配置过渡，新配置应使用 `moboxgame.vip.admin`。旧三等级节点仅用于兼容，新建组应使用六档新节点。

## 常见问题

### 同时拥有多个 VIP 时，当前生效哪个等级

当前生效等级由 `active_level` 决定。首次获得任意余额时会自动选择仍有余量的最高 VIP 等级；管理员撤销或当前等级耗尽后，也会按等级编号最高者自动重选。例如 VIP 剩 100 天而 MVP 剩 1 天，当前等级耗尽后会自动选择 MVP。玩家可在冷却结束后使用 `/vip switch <等级>` 手动切换到任意仍有余额的等级。

### 未生效等级的剩余时长会减少吗

不会。只有当前生效等级随时间消耗；其他等级余额冻结，只有在当前等级耗尽后的溢出时间结算中才会按等级从低到高被扣除。

### 为什么离线很久后低级 VIP 也会减少

当前等级耗尽后，延续的剩余时间会按等级从低到高依次扣除其他仍有余额的等级。这样可以避免只持有某个档位时出现时间空档。

### 切换时提示冷却中

手动切换默认有 3600 秒冷却。等待提示的剩余时间后再次执行 `/vip switch <等级>` 即可。自动回退、自动选择和管理员撤销后的自动重选不受该冷却限制。

### 旧服务器升级后余额如何迁移

升级首次启动时，插件读取旧 `mg_player_profile` 与 `mg_vip_grant` 中尚未过期的授予，按迁移时刻换算为剩余时长并写入新余额表，同时自动选择当前生效等级。新账户表已有该玩家记录时会跳过，不会重复导入旧权益。

### 旧服务器升级后为什么没有出现等级 4-6

插件不会覆盖已有的 `vip.yml`。旧数据仍可按等级编号 1-3 安全使用；需要六档时，请参考新模板手动补充等级 4-6，并按新组名调整 LuckPerms 配置。

### 玩家已经是 VIP，但 LuckPerms 组没有变化

检查：

1. LuckPerms 是否已启用。
2. `vip.yml` 中的组名是否已在 LuckPerms 中创建。
3. `config.yml` 中 `luckperms.enabled` 是否为 `true`。
4. 执行 `/vipadmin reload` 或让玩家重新加入。
5. 查看服务器控制台是否有 LuckPerms 同步错误。

### VIP 时间耗尽后没有降级

检查 `luckperms.default-group` 是否存在，并确认 LuckPerms 可用。在线玩家会在结算周期后自动重选并同步，离线玩家会在下次加入时结算并同步。

### 玩家无法领取每日奖励

检查：

1. 玩家当前生效等级是否仍有剩余时长。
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
