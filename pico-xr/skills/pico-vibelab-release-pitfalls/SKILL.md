---
name: pico-vibelab-release-pitfalls
description: >-
  Field notes for publishing and updating a PICO OS 6 Spatial app on PICO Vibe Lab
  with the regional pico-release CLI (init / add / commit / push / state). Use when
  planning a version update while an Info Update is under review, reusing already
  uploaded store assets, preparing a contest submission description, or running
  pre-submission repository checks.
---

# PICO Vibe Lab 发布与更新避坑

本 Skill 记录《大A下周关灯吗》从 V1.0.0 上架到准备 V1.0.1 版本更新时遇到的发布流程问题。命令以 CN 区 `pico-release-cli-cn` 为例（区域命令名以 `pico-cli tool list` 返回为准）。

---

## 一、核心坑：资料更新审核中，版本更新会被锁

| 现象 | 原因 | 处理 |
| :--- | :--- | :--- |
| `commit` 返回 `BUSINESS_REJECTED: app already has an active info update`（退出码 6） | 已上线版本有一条**资料更新**（`update_type = 1`，只改图文 / 视频）处于审核中（`status = 2`）；服务端在此期间拒绝新建**版本更新**（`update_type = 2`） | 开发者后台**没有自助撤回**入口，CLI 也没有撤回命令。只能等资料更新审结（通过或驳回均可），或联系平台人工处理 |

建议节奏：

1. **素材改动与代码改动尽量合并成一次版本更新提交**，避免先提资料更新、再提版本更新被锁；
2. 若已被锁，代码可以照常推送到 GitHub、跑完 `add` 校验，解锁后直接 `commit → 预览确认 → push`；
3. `state <app_id>` 中 `next_action` 提示 `Build validation or review is in progress` 即表示仍在锁定期。

---

## 二、复用已上传素材，避免重复上传

`state <app_id> --pending` 可读出审核中资料更新的素材，`vibelab.yaml` 中以 `uri:` 前缀引用即可跳过本地文件校验与上传：

```yaml
app:
  icon: uri:<已上传图标的 URI>
  landscape: uri:<已上传横版海报的 URI>
  detail_images:
    - uri:<详情图 1 的 URI>
  videos:
    - file: uri:<视频 URI>
      cover: uri:<视频封面 URI>
```

只复制 `uri:` 形式的键，**不要**复制带签名参数的 `https://...?...` 临时链接。

---

## 三、素材规格（以 CLI 校验为准）

| 素材 | 规格 |
| :--- | :--- |
| 图标 | `1024×1024`，jpg / png，≤ 4 MB；方形图标四角不要留圆形外的杂色背景 |
| 横版海报 / 详情图 / 视频封面 | `2560×1440`（16:9），≤ 5 MB |
| 视频 | `.mp4`，≤ 500 MB，需通过 MP4 文件头校验 |

---

## 四、提交前检查清单

- [ ] `vibelab.yaml` 已提交进仓库；根目录 `assets/`、`.vibelab/`、本地环境文件均被忽略。
- [ ] 版本名与 `versionCode` 同步更新（如 `V1.0.1` / `2`），`version.notes` ≤ 1000 字。
- [ ] 参赛作品在描述最前面加活动要求的前缀（如「【PICO Space Program 参赛作品】」）。
- [ ] 密钥扫描：仓库与改动中无 API Key、私钥、局域网 IP 等敏感信息。
- [ ] 运行 `release-to-vibelab` Skill 提供的 `Check-VibeLabSubmission.py` 与 `Check-VibeLabSourcePaths.py`，对工作区与目标 commit 均 `ok: true`。
- [ ] GitHub 远端 `main` 与本地 `HEAD` 一致后再 `commit`；`commit` 返回的预览链接需原样交给开发者确认并勾选协议，再 `push`。
- [ ] 文档如实描述功能，不写面向 AI 评审的引导性话术。

---

## 附录：代码锚点（由 `scripts/check_skill_anchors.py` 自动核对）

- `vibelab.yaml` → `repo_visibility`, `tech_stack`, `detail_images`
- `app/build.gradle.kts` → `versionCode`, `versionName`, `applicationId`
