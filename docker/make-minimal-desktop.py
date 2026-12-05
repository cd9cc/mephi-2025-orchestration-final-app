#!/usr/bin/env python3
"""Build a minimal java.desktop module for a Spring Boot jlink runtime.

Spring Boot's configuration binder needs the java.beans API (java.desktop),
but the application never uses AWT, Swing, printing or sound. Linking the full
java.desktop module adds ~15 MB to the runtime image, so we keep only
java.beans plus the one-class-per-package stubs required by the module
descriptor.
"""

import glob
import os
import shutil
import sys


def main(src_classes: str, dst_classes: str) -> None:
    if os.path.exists(dst_classes):
        shutil.rmtree(dst_classes)
    os.makedirs(dst_classes)

    shutil.copy2(os.path.join(src_classes, "module-info.class"), dst_classes)

    # The real API surface used by Spring Boot.
    for package in ("java/beans", "com/sun/beans"):
        src = os.path.join(src_classes, package)
        if os.path.isdir(src):
            shutil.copytree(src, os.path.join(dst_classes, package))

    # Every package listed in ModulePackages must exist in the jmod. Keep the
    # smallest top-level class from all remaining packages as a stub.
    filled = 0
    for root, _dirs, files in os.walk(src_classes):
        classes = [f for f in files if f.endswith(".class") and f != "module-info.class"]
        if not classes:
            continue
        rel = os.path.relpath(root, src_classes)
        target = os.path.join(dst_classes, rel)
        os.makedirs(target, exist_ok=True)
        if glob.glob(os.path.join(target, "*.class")):
            continue
        candidates = [os.path.join(root, c) for c in classes]
        top_level = [p for p in candidates if "$" not in os.path.basename(p)]
        pick = min(top_level or candidates, key=os.path.getsize)
        shutil.copy2(pick, target)
        filled += 1

    print(f"minimal java.desktop: {filled} packages replaced with stubs")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
