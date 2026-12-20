# 图片 / PDF 档案处理经验手册（可执行版）

> **隐私红线**：扫描件含个人信息（名单、公示、证件号、手机号等）时，**禁止读取图内内容**：不得 `read` 查看原图/预览/生成后查看的缩略图，不得 OCR 或输出图内文字；只做非视觉处理（`rotate`/`crop`/`clean`/角度统计），脚本只打印尺寸/角度/像素数。需要看图确认先问用户。

> 这份文件是 `AGENTS.md`「图片 / PDF 档案处理：通用提示词工程」的配套操作手册。
> **执行任何图片裁切、矫正、清洁、PDF 合成、增量重做或文件投递前，先读本文件。**
> 验收标准只有一条：**一个新的对话只读本文件 + `AGENTS.md`，就能照做并验收**；看不懂的命令或没写出的路径视为文档不合格。
> **复用优先（硬规则）**：本文件 + `tools/image_pdf.py` 就是现成方法。先复用，禁止每次另写一套脚本/管线；现有工具确实不覆盖时才新增，新增后立即沉淀到这里。

## 0.1 先用现成工具（禁止重复造轮子）

```bash
cd /home/SQL916/projects/ocrscanner-fix

# 看图片尺寸/模式/字节数/mtime（支持目录或逐个文件）
python3 tools/image_pdf.py inspect '<目录或文件>' ...

# 裁边：逐页自适应去顶部黑带，再按需裁右/底/左
python3 tools/image_pdf.py crop '<源图>' '<输出图>' --auto-top --max-top 120 --threshold 200 --band 6 --right 0 --bottom 0
# 无黑边或已确定框时：--top/--left/--right/--bottom 直接给裁剪量（px）；--auto-top 从 --top 起继续探测

# 单图旋转矫正（保持原画布尺寸，白底，BICUBIC；PIL 约定正角度=逆时针）
python3 tools/image_pdf.py rotate '<源图>' '<输出图>' --angle <角度>

# 清洁/增强：白平衡 + 背景压平；默认自动保护彩色像素（照片/印章/彩色线）
python3 tools/image_pdf.py clean '<源图>' '<输出图>'
# 纯文字页可关彩色保护：--no-protect-color；彩色阈值用 --color-delta <30> 调整

# 按显式页序整份重建 PDF（默认 2480x3428 / 300dpi；比例偏差 >1% 会中止）
python3 tools/image_pdf.py build-pdf '<输出.pdf>' '<页1>' '<页2>' ... \
  --width 2480 --height 3428 --dpi 300
# 页很多时用清单文件（每行一个路径，# 开头为注释）：
# python3 tools/image_pdf.py build-pdf '<输出.pdf>' --from-list '<pages.txt>'

# 验收 PDF：输出 file/pages/mediabox_sizes/bytes/mtime(整数秒)/sha256
python3 tools/image_pdf.py verify-pdf '<输出.pdf>' --pages <期望页数> --unique-size
```

- 能直接跑工具就不要复制下文代码片段重写；下文代码用于理解原理或工具未覆盖的裁边/清洁场景。
- 若你新写了通用脚本，放到 `tools/` 并更新本手册，让下一个对话直接复用。

## 0.2 先认环境和工具

| 名称 | 含义 | 用法 |
|---|---|---|
| `host-android` | 本机 Android 宿主（手机内置存储从这里读） | `rsh host-android '<命令>'`；上传文件用 `rsh host-android "cat > '<远端路径>'" < 本地文件` |
| `fedora` | 通过 ssh config 配置的主机别名（有挂载目录） | `scp -q 本地文件 'fedora:<远端目录>/'`；读/校验用 `rsh fedora '<命令>'` |
| `/tmp/opencode/<任务名>/` | 本机临时工作区（放源图、中间图、本地 PDF） | `mkdir -p /tmp/opencode/<任务名>` |
| `session-search` | 查历史会话的只读工具 | `session-search search/list/show/tree`，详见 `skill: session-search` |
| Python + PIL / numpy | 容器已装（当前 PIL 11.1.0 / numpy 2.2.4） | `python3 - <<'PY' ... PY` |
| `rsh` | 替代裸 `ssh` 的远程命令工具 | 远程命令一律 `rsh host '<cmd>'`，连续失败 2 轮停手报告 |

> 不要用 `find` 在磁盘乱找。源目录、目标目录不知道在哪里：先问用户，或在用户给过的路径/挂载点里用 `ls`、`stat` 核对。

## 1. 标准流程（照着顺序做）

### Step 1：先找原始约定和历史做法

任务涉及「之前改过」「之前的分组」「上次怎么放」时，先查历史，不凭记忆：

```bash
session-search search '<关键词>' --limit 5
session-search show '<session-id>' --seq-from <起始> --seq-to <结束> --full
```

从旧会话里提取 6 样东西并记录到临时笔记：

1. 原始用户指令原文（尤其是分组、页序、文件名、要求不要覆盖什么）；
2. 源目录和目标路径；
3. 已验证成功的处理命令/脚本；
4. 用户反馈过的问题（歪斜、颜色、保护区域、催促）；
5. 输出规格（页面尺寸、dpi、命名）；
6. 上次的验收和回报格式。

旧会话的临时输出也算线索，但**以当前真实文件和用户最新指令为准**。

### Step 2：盘点源文件与目标位置

```bash
# 手机端源目录：看文件名、大小、修改时间
rsh host-android "ls -la --time-style=full-iso '<手机源目录>'"
rsh host-android "stat -c '%Y %s %n' <手机源目录>/*"

# 本机已有产物 / 旧 PDF
ls -la --time-style=full-iso '<本地输出目录>'

# 目标端（先确认路径真实存在，再谈覆盖）
rsh host-android "ls -la --time-style=full-iso '<手机目标目录>'"
rsh fedora "ls -la --time-style=full-iso '<fedora 目标目录>'"
```

- 变动判断：**修改时间 `mtime` + 字节数 `size`**（必要时加 `sha256sum`）；用户说「我又改了」必须重新扫，不能沿用上次拉的图。
- 输入优先级：全尺寸原图/导出图 > 缩略图/分享图。拿到图后必须核对像素尺寸：

```bash
python3 - <<'PY'
from pathlib import Path
from PIL import Image
for p in sorted(Path('/tmp/opencode/<任务名>').glob('*')):
    if p.is_file():
        try:
            with Image.open(p) as im:
                print(p.name, im.size, im.mode)
        except Exception as e:
            print(p.name, 'NOT_IMAGE', e)
PY
```

### Step 3：把需要的图拉到本机临时目录

```bash
mkdir -p /tmp/opencode/<任务名>

# 方式 A：只拉变化的若干张（逐张）
rsh host-android "cat '<手机源目录>/<文件名>'" > "/tmp/opencode/<任务名>/<文件名>"

# 方式 B：用 tar 管道批量拉，中文文件名安全
rsh host-android "tar -C '<手机源目录>' -cf - '<文件通配或列表>'" \
  | tar -C /tmp/opencode/<任务名> -xf -
```

拉完核对尺寸和修改时间，不要覆盖手机端源图。

### Step 4：图像处理（按需，先诊断再批量）

#### 4.1 裁边

原则：**逐页自适应，不套别页阈值**。顶部黑带高度每页不同；检测必须限定在当前页面宽度内，避免页面外干扰。
**先跑 `tools/image_pdf.py crop`（见 §0.1）**；先小样确认 `--threshold/--band/--max-top` 和裁剪量。下面是工具内部逻辑，不需要重写：

```python
from PIL import Image
im = Image.open(src).convert('RGB')
gray = im.convert('L')
w, h = im.size
limit = int(h * 0.05)          # 最多看顶部 5%，按需调整
top = 0
while top < limit:
    band = gray.crop((0, top, w, min(top + 6, h)))
    if min(band.getdata()) >= 200:   # 该 6px 带内没有低于阈值的暗像素
        break
    top += 1
out = im.crop((left, top, right, bottom))  # left/right/bottom 逐页核对或检测
out.save(dst, quality=95, subsampling=0)
```

- `left/right/bottom` 若也自动检测，检测范围和结果要记录；
- 纸张铺满画面、没有纸边可检时，不要硬裁；只去明确黑边；
- 裁切前先看内容是否贴边（表格/装订线），避免切掉内容；源图本身扫描偏移导致的贴边问题，裁切救不了，要如实说明。

#### 4.2 歪斜矫正

原则：**角度只信稳定几何结构**（长表格线/边框/整页文本行投影），不能手写/签名主导。先测原角度，再旋转，再复测残余。

```python
from PIL import Image
im = Image.open(src).convert('RGB')
# angle 由线检测/投影估计得出，单位：度；方向按实际图验证
fixed = im.rotate(angle, resample=Image.BICUBIC, fillcolor=(255, 255, 255))
fixed.save(dst, quality=95, subsampling=0)
```

- `expand` 默认 False，保持原画布尺寸；不要对同一张图重复旋转；
- 角度方向约定：**PIL `Image.rotate(angle)` 正角度 = 逆时针（CCW）**；工具同此约定并会打印提示。若残余角随方向变大，就把角度取反后重测；
- 旋转后重新测残余角度，至少核对整体 + 上/中/下区域；低置信度先出小样确认；
- 不要硬套另一页的角度。

#### 4.3 清洁 / 背景增强（可选；保护颜色）

原则：**先去偏色，再压平背景、轻拉对比**；保护黑场避免噪点；彩色照片、印章、徽标、彩色图表必须单独保护，不能统一重对比。
**先跑 `tools/image_pdf.py clean`（见 §0.1）**：默认把 `max(R,G,B)-min(R,G,B) > --color-delta(30)` 的像素识别为彩色保护区域，用原图像素回填并对 mask 做 `--feather(15)` 羽化；纯文字页可 `--no-protect-color`。下面是工具内部做法供理解/自定义：

```python
import numpy as np
from PIL import Image, ImageFilter

im = Image.open(src).convert('RGB')
arr = np.asarray(im, dtype=np.float32)

# 1) 按通道纸面白平衡（亮区/纸面候选，阈值按实际图确认）
lum = arr.mean(axis=2)
paper = lum > np.percentile(lum, 70)
white = np.percentile(arr[paper], 95, axis=0)
arr = np.clip(arr * (255.0 / np.maximum(white, 1.0)), 0, 255)
balanced = Image.fromarray(arr.astype(np.uint8))

# 2) 灰度背景压平（小图估背景 → 放大 → 保护黑场）
gray = balanced.convert('L')
w, h = gray.size
small = gray.resize((max(1, w // 8), max(1, h // 8)), Image.BILINEAR)
bg_small = small.filter(ImageFilter.GaussianBlur(20))
bg = np.asarray(bg_small.resize((w, h), Image.BILINEAR), dtype=np.float32)
bg = np.maximum(bg, 80.0)
out = np.clip(np.asarray(gray, dtype=np.float32) * (248.0 / bg), 0, 255)
result_gray = Image.fromarray(out.astype(np.uint8)).convert('RGB')

# 3) 彩色保护区域用原图，接缝用羽化 mask 混合
# mask: PIL 'L' 图，保护区域=255，其余=0；mask 先做 GaussianBlur 羽化
# result = Image.composite(im, result_gray, mask)
result = result_gray  # 无彩色保护区域时可用；有照片/印章时必须 merged
result.save(dst, quality=95, subsampling=0)
```

- 空白/半空白页也要处理，但参数更保守，别把噪点/底色放大；
- 彩色区域保护规则：照片只做温和提亮或不处理；印章/徽标保留原色，周围不拉高对比；
- 用户已在外部工具手工修过的页，合成时**按原样使用**，不再自动 deskew/clean；
- 中间图用高质量参数（如 JPEG `quality=95, subsampling=0`）避免二次压缩。

#### 4.4 处理结果自检

- 逐页记录：裁切框、角度（前/后/残余）、增强参数、保护区域；
- 看尺寸/方向/边缘/接缝/颜色；必要时生成缩略对比图；
- 发现问题先修单页，再批量。

### Step 5：合成 PDF

先确定规格（从用户指令或旧 PDF/历史约定来），不要悄悄改页面尺寸或 dpi。
**优先直接跑 `tools/image_pdf.py build-pdf`（见 §0.1）**，不要另写脚本；下面的代码只用于说明工具内部做法或需要自定义时参考：

```python
from PIL import Image

# 按约定顺序写死页列表，防止漏页/乱序
sources = [
    '/tmp/opencode/<任务名>/<页1>',
    '/tmp/opencode/<任务名>/<页2>',
    # ...
]
out_path = '<本地输出目录>/<文件名>.pdf'
PAGE_W, PAGE_H = 2480, 3428   # 若约定不同，按约定改；同时核对目标宽高比
pages = []
for src in sources:
    im = Image.open(src).convert('RGB')
    if im.size != (PAGE_W, PAGE_H):
        # 同宽高比直接缩放到规格；比例不同先和用户确认页面留白/裁切策略
        im = im.resize((PAGE_W, PAGE_H), Image.LANCZOS)
    pages.append(im)
pages[0].save(
    out_path,
    save_all=True,
    append_images=pages[1:],
    resolution=300.0,
)
print('pages=', len(pages), '->', out_path)
```

- **每次从最新源图整份重建**，不要手工替换 PDF 第 N 页；
- 不用在线转换服务；中间文件和本地 PDF 放独立工作目录；
- 增量任务只重建受影响的那份 PDF，其余文件不动。

PDF 验收：

```bash
# 页数（每个页面对象通常各有一个 MediaBox）
grep -a -o 'MediaBox' '<file>.pdf' | wc -l

# 打印每页 MediaBox 与文件信息
python3 - '<file>.pdf' <<'PY'
import re, sys
b = open(sys.argv[1], 'rb').read()
boxes = re.findall(rb'/MediaBox\s*\[([^\]]+)\]', b)
print('pages=', len(boxes), 'sizes=', sorted(set(x.decode(errors='replace') for x in boxes)))
PY

stat -c '%s %y %n' '<file>.pdf'
```

- 核对：页数 == 约定页数、页序没错、页面尺寸一致、文件可打开、大小/mtime 合理；
- 汇报里写明哪些产物重建了、哪些未动。

### Step 6：投递到各端并逐端校验

**本机 Android 内置存储（host-android）：**

```bash
# 覆盖写入
rsh host-android "cat > '<手机目标目录>/<文件名>'" < '<本地PDF>'

# 校验远端字节数和 sha256（与 verify-pdf 的输出口径一致）
rsh host-android "stat -c '%s %Y %n' '<手机目标目录>/<文件名>'; sha256sum '<手机目标目录>/<文件名>'"
sha256sum '<本地PDF>'
```

**fedora / 挂载目录：**

```bash
# 先确认目标目录存在（路径对不上时先 ls 挂载点/实际目录，不要擅自换位置）
rsh fedora "ls -ld '<fedora目标目录>'"

# 覆盖上传
scp -q '<本地PDF>' 'fedora:<fedora目标目录>/'

# 校验远端
rsh fedora "stat -c '%s %Y %n' '<fedora目标目录>/<文件名>'; sha256sum '<fedora目标目录>/<文件名>'"
```

- **送达判据**：本地与目标端 `bytes` 和 `sha256` 必须完全一致；远端 `mtime`（`stat -c %Y`，整数秒）只记录写入时间，不要求等于本地生成时间（除非用保留时间戳的同步方式）；`ls --time-style=full-iso` 仅用于盘点源文件。
- 两端都核对大小+sha256 一致才算送达；
- 路径是用户口语时（例如说挂载了但目录名不同），先用 `ls` 找真实目录，找不到再问用户；
- 连续 2 轮远程失败就停手，报告现象和已试命令。

### Step 7：回报格式

```text
已完成：
- <文件名>：<页数> 页，<字节数> bytes，mtime <时间>；本地 <路径> / 手机 <路径> / fedora <路径>（两端 sha256 一致）
处理说明：
- 重建：<哪些文件/页>；未变：<哪些文件/页>
- 参数：<裁切框/角度前→后及残余/增强/保护区域>
- 异常/未确认：<无则写无>
```

## 2. 复用旧会话 / 旧脚本

```bash
# 续跑旧会话（先确认模型可用/余额；范围、源、输出、禁止事项一次讲清）
opencode run --session '<session-id>' -m '<可用模型>' --auto '<明确任务>'
```

- 旧会话报余额不足或被中断：如实告知，不要假装完成；改走上面本手册里已验证流程完成，并做同样验收；
- 新稳定下来的命令/经验补进本文件，不要只留在某个对话里；
- 这就是用户反复强调的验收标准：**文档必须让下一个对话看懂、能执行**。

## 3. 常见事故与规避

| 事故 | 规避动作 |
|---|---|
| 套用别页裁切框/固定阈值 | 每页重新检测；先用小样验证 |
| 手写笔画主导歪斜角 | 只信长表格线/打印线框/版面投影；RANSAC/多线投票；旋转后复测 |
| 统一强对比导致彩色/印章变色 | 分区保护，彩色区域用原图或温和提亮，接缝羽化 |
| 拿缩略/分享图当高清源 | 先 `PIL.Image.size` 核对；优先原图/全尺寸导出 |
| 用户改图后仍用旧缓存 | 每次重新 `stat` 对比 mtime+size；只拉变化的图 |
| 页序/页数错或手工换 PDF 页 | 显式页列表 + 整份重建 + 页数断言 |
| 重复旋转 / 二次压缩 / 过度锐化 | 记录已处理状态；一步到位；中间图高质量保存 |
| 路径靠猜，覆盖错目录 | 先 `ls` 确认真实挂载点和目标目录；写后逐端校验 |
| 只说“已完成”未验证 | 本地/远端 bytes+sha256 全对上再回报（远端 mtime 只记录写入时间） |

## 4. 最短开工检查（贴给新对话）

1. 读 `AGENTS.md` 红线 + 本手册；
2. 明确输入、分组/页序、输出路径、验收标准；
3. `session-search` 找旧约定（如有）；
4. `stat`/`ls` 盘点并拉源图，核对像素尺寸；
5. 小样验证处理参数；保护已手改页和彩色区域；
6. 按规格整份重建 PDF，核对页数/MediaBox；
7. 投递所有目标端，逐端校验 bytes+sha256（远端 mtime 仅记录写入时间）；
8. 按 Step 7 的格式回报，列出重建项与未变项。
