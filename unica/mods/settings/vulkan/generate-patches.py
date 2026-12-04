#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Generate additions and a narrow hook; never edit decoded input smali."""
import datetime
import difflib
from pathlib import Path
import shutil
import sys

here = Path(__file__).resolve().parent
fw, ui, base = map(Path, sys.argv[1:])
name = 'smali_classes2/android/graphics/GraphicsStatsService.smali'
old = (base / name).read_text()
start = old.index('.method public blacklist requestRenderEngineFor(Ljava/lang/String;)I\n')
end = old.index('.end method', start)
method = old[start:end]
assert '.locals 5' in method
anchor = '''    invoke-virtual {v4, v1, p1}, Landroid/app/AppOpsManager;->checkPackage(ILjava/lang/String;)V

    iget-object p0, p0, Landroid/graphics/GraphicsStatsService;->mGraphicsRendererPolicy:Landroid/graphics/rendererpolicy/GraphicsRendererPolicy;
'''
assert method.count(anchor) == 1, 'Package validation / renderer policy contract changed'
replacement = '''    invoke-virtual {v4, v1, p1}, Landroid/app/AppOpsManager;->checkPackage(ILjava/lang/String;)V

    iget-object v4, p0, Landroid/graphics/GraphicsStatsService;->mContext:Landroid/content/Context;

    invoke-static {v4, p1, v1}, Lio/mesalabs/unica/vulkan/VulkanPolicy;->getOverride(Landroid/content/Context;Ljava/lang/String;I)I

    move-result v4

    if-ltz v4, :unica_vulkan_stock

    move p0, v4

    goto :unica_vulkan_selected

    :unica_vulkan_stock
    iget-object p0, p0, Landroid/graphics/GraphicsStatsService;->mGraphicsRendererPolicy:Landroid/graphics/rendererpolicy/GraphicsRendererPolicy;
'''
changed = method.replace(anchor, replacement)
anchor = '    move-result p0\n    :try_end_0\n'
assert changed.count(anchor) == 1
changed = changed.replace(anchor, '    move-result p0\n\n    :unica_vulkan_selected\n    :try_end_0\n')
new = old[:start] + changed + old[end:]
renderer_name = 'smali_classes2/android/graphics/HardwareRenderer.smali'
renderer_old = (base / renderer_name).read_text()
renderer_anchor = '''    invoke-static {p0}, Landroid/graphics/HardwareRenderer;->nSetRendererAsGl(Z)V

    return-void
'''
assert renderer_old.count(renderer_anchor) == 1, 'Samsung native renderer override contract changed'
renderer_new = renderer_old.replace(renderer_anchor, '''    invoke-static {p0}, Landroid/graphics/HardwareRenderer;->nSetRendererAsGl(Z)V

    invoke-static {p0}, Lio/mesalabs/unica/vulkan/NativeVulkan;->setRendererAsGl(Z)V

    return-void
''')
thread_name = 'smali/android/app/ActivityThread.smali'
thread_old = (base / thread_name).read_text()
thread_anchor = '''    invoke-static {v0}, Landroid/graphics/HardwareRenderer;->setContextForInit(Landroid/content/Context;)V

    iget-boolean v0, v9, Landroid/app/ActivityThread$AppBindData;->persistent:Z
'''
assert thread_old.count(thread_anchor) == 1, 'Early app-bind HWUI initialization contract changed'
thread_new = thread_old.replace(thread_anchor, '''    invoke-static {v0}, Landroid/graphics/HardwareRenderer;->setContextForInit(Landroid/content/Context;)V

    iget-object v0, v9, Landroid/app/ActivityThread$AppBindData;->appInfo:Landroid/content/pm/ApplicationInfo;

    iget-object v0, v0, Landroid/content/pm/ApplicationInfo;->packageName:Ljava/lang/String;

    invoke-direct {v1, v0}, Landroid/app/ActivityThread;->getRenderEngineType(Ljava/lang/String;)V

    iget-boolean v0, v9, Landroid/app/ActivityThread$AppBindData;->persistent:Z
''')

def header(subject):
    return ('From 0000000000000000000000000000000000000000 Mon Sep 17 00:00:00 2001\n'
            'From: UN1CA <unica@local>\nSubject: [PATCH] ' + subject + '\n\n'
            'Generated from settings/vulkan/java.\n\n')

def additions(source, dex):
    result = ''
    # D8 also emits shared R8 annotations already supplied by Settings. Ship
    # only our namespace so existing modules cannot get duplicate classes.
    files = sorted((source / 'io/mesalabs/unica/vulkan').rglob('*.smali'))
    assert files, 'Compiled classes missing'
    for f in files:
        path = dex + '/' + f.relative_to(source).as_posix()
        lines = f.read_text().splitlines(keepends=True)
        result += (f'diff --git a/{path} b/{path}\nnew file mode 100644\n--- /dev/null\n+++ b/{path}\n'
                   f'@@ -0,0 +1,{len(lines)} @@\n')
        result += ''.join('+' + line for line in lines) + '\n'
    return result

def write(path, content):
    if path.exists() and path.read_text() != content:
        shutil.copy2(path, str(path) + '.bak.' + datetime.datetime.now().strftime('%Y%m%d_%H%M%S_%f'))
    path.write_text(content)
    print(path)

patch = (header('Honor per-user Vulkan app exclusions after package validation')
         + f'diff --git a/{name} b/{name}\n'
         + ''.join(difflib.unified_diff(old.splitlines(keepends=True), new.splitlines(keepends=True),
                   fromfile='a/' + name, tofile='b/' + name, n=3))
         + f'diff --git a/{renderer_name} b/{renderer_name}\n'
         + ''.join(difflib.unified_diff(renderer_old.splitlines(keepends=True), renderer_new.splitlines(keepends=True),
                   fromfile='a/' + renderer_name, tofile='b/' + renderer_name, n=3))
         + f'diff --git a/{thread_name} b/{thread_name}\n'
         + ''.join(difflib.unified_diff(thread_old.splitlines(keepends=True), thread_new.splitlines(keepends=True),
                   fromfile='a/' + thread_name, tofile='b/' + thread_name, n=3))
         + additions(fw, 'smali_classes6'))
write(here.parent / 'smali/system/framework/framework.jar/0006-Add-per-app-Vulkan-policy.patch', patch)
write(here.parent / 'smali/system/priv-app/SecSettings/SecSettings.apk/0021-Add-Vulkan-app-selection.patch',
      header('Add searchable Vulkan app selection and live app process restart') + additions(ui, 'smali_classes4'))
