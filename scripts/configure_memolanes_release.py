"""Configure a Tracelet checkout to consume the binaries from its release."""

import hashlib
from pathlib import Path
import re
import sys


def replace_once(path: Path, pattern: str, replacement: str) -> None:
    updated, count = re.subn(pattern, lambda _: replacement, path.read_text())
    if count != 1:
        raise ValueError(f"{path}: expected one match for {pattern!r}, found {count}")
    path.write_text(updated)


def configure(assets: Path, repository: str, tag: str, version: str) -> None:
    release_url = f"https://github.com/{repository}/releases/download/{tag}"
    framework = assets / "TraceletCore.xcframework.zip"
    checksum = hashlib.sha256(framework.read_bytes()).hexdigest()

    replace_once(
        Path("Package.swift"),
        r'path: "sdk/rust-core/out/TraceletCore\.xcframework"',
        f'url: "{release_url}/{framework.name}",\n            checksum: "{checksum}"',
    )

    gradle = Path("packages/tracelet_android/android/build.gradle")
    replace_once(
        gradle,
        r"(?m)^allprojects \{\n    repositories \{",
        f"""rootProject.allprojects {{
    repositories {{
        exclusiveContent {{
            forRepository {{
                ivy {{
                    url = uri("{release_url}")
                    patternLayout {{
                        artifact("[artifact]-[revision](-[classifier]).[ext]")
                        ivy("[module]-[revision].[ext]")
                    }}
                    metadataSources {{ gradleMetadata() }}
                }}
            }}
            filter {{ includeVersion("com.ikolvi", "tracelet-sdk", "{version}") }}
        }}""",
    )
    replace_once(
        gradle,
        r'api\("com\.ikolvi:tracelet-sdk:[^"]+"\)',
        f'api("com.ikolvi:tracelet-sdk:{version}")',
    )


if __name__ == "__main__":
    assets_dir, owner_repo, release_tag, sdk_version = sys.argv[1:]
    configure(Path(assets_dir), owner_repo, release_tag, sdk_version)
