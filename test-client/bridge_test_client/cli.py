"""Command-Line Interface for A11yAdbUI Android Bridge Test Client."""

from __future__ import annotations
import argparse
import os
import sys
import time
from typing import Any

from .client import BridgeClient
from .protocol import (
    FRAME_BINARY,
    FRAME_JSON,
    BinaryIconFrame,
    BridgeError,
    FramingError,
    ProtocolError,
    validate_image_bytes,
)


def format_timestamp_ms(ts: int | None) -> str:
    if not ts or ts <= 0:
        return "N/A"
    try:
        return time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(ts / 1000))
    except Exception:
        return str(ts)


def cmd_ping(client: BridgeClient, args: argparse.Namespace) -> int:
    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print("Connected.")
        start_time = time.perf_counter()
        req_ts = int(time.time() * 1000)
        payload = client.ping(req_ts)
        elapsed_ms = (time.perf_counter() - start_time) * 1000

        print("ping: OK")
        print(f"  pong: {payload.get('pong')}")
        print(f"  timestamp_ms: {payload.get('timestamp_ms')}")
        print(f"  bridge_uptime_ms: {payload.get('bridge_uptime_ms')} ms")
        print(f"  round_trip_time: {elapsed_ms:.2f} ms")
    return 0


def cmd_capabilities(client: BridgeClient, args: argparse.Namespace) -> int:
    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print("Connected. Querying capabilities...")
        caps = client.get_capabilities()
        print("\n--- Bridge Capabilities ---")
        print(f"  Protocol Version:           {caps.get('protocol_version')}")
        print(f"  Supported Protocol Versions: {caps.get('supported_protocol_versions')}")
        print(f"  Bridge Version:             {caps.get('bridge_version')}")
        print(f"  Bridge Package:             {caps.get('bridge_package')}")
        print(f"  Android API Level:          {caps.get('android_api_level')}")
        print(f"  Device Locale:              {caps.get('device_locale')}")
        print(f"  Capabilities:               {', '.join(caps.get('capabilities', []))}")
        print(f"  Supported Icon Formats:     {', '.join(caps.get('icon_formats', []))}")
        print(f"  Max Frame Size:             {caps.get('max_frame_size')} bytes")
    return 0


def cmd_apps(client: BridgeClient, args: argparse.Namespace) -> int:
    include_system = args.include_system or args.system_only
    include_disabled = not args.exclude_disabled
    launchable_only = not args.all_apps

    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print(
            f"Querying applications (include_system={include_system}, system_only={args.system_only}, "
            f"include_disabled={include_disabled}, launchable_only={launchable_only}, "
            f"sort_by={args.sort_by}, sort_order={args.sort_order})..."
        )
        data = client.get_apps(
            include_system=include_system,
            include_disabled=include_disabled,
            launchable_only=launchable_only,
            sort_by=args.sort_by,
            sort_order=args.sort_order,
            system_only=args.system_only,
        )

        apps = data.get("apps", [])
        total_count = data.get("total_count", len(apps))

        print(f"\nFound {total_count} installed applications:\n")
        print(f"{'#':<4} {'Label':<28} {'Package Name':<35} {'Version':<14} {'Type':<8} {'Status':<8}")
        print("-" * 105)

        limit = args.limit if args.limit and args.limit > 0 else len(apps)
        for i, app in enumerate(apps[:limit], 1):
            label = str(app.get("label", ""))[:26]
            pkg = str(app.get("package_name", ""))[:33]
            ver = str(app.get("version_name", ""))[:12]
            app_type = "SYSTEM" if app.get("is_system_app") else "USER"
            status = "ENABLED" if app.get("is_enabled") else "DISABLED"
            print(f"{i:<4} {label:<28} {pkg:<35} {ver:<14} {app_type:<8} {status:<8}")

        if limit < len(apps):
            print(f"... and {len(apps) - limit} more applications (use --limit 0 to view all)")
    return 0


def cmd_app(client: BridgeClient, args: argparse.Namespace) -> int:
    pkg_name = args.package_name
    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print(f"Querying application details for: {pkg_name}...")
        try:
            details = client.get_app(pkg_name)
        except BridgeError as e:
            if e.code == "APP_NOT_FOUND":
                print(f"\n[ERROR] Application '{pkg_name}' is not installed on device.")
                return 1
            raise

        print(f"\n--- Application Details: {details.get('label')} ({pkg_name}) ---")
        print(f"  Package Name:       {details.get('package_name')}")
        print(f"  Label:              {details.get('label')}")
        print(f"  Version Name:       {details.get('version_name')}")
        print(f"  Version Code:       {details.get('version_code')}")
        print(f"  Type:               {'SYSTEM' if details.get('is_system_app') else 'USER'}")
        print(f"  Enabled:            {details.get('is_enabled')}")
        print(f"  Installer:          {details.get('installer') or 'None (Sideloaded/Preinstalled)'}")
        print(f"  Code Path:          {details.get('code_path')}")
        print(f"  Min SDK Version:    {details.get('min_sdk_version')}")
        print(f"  Target SDK Version: {details.get('target_sdk_version')}")
        print(f"  First Installed:    {format_timestamp_ms(details.get('first_install_time_ms'))}")
        print(f"  Last Updated:       {format_timestamp_ms(details.get('last_update_time_ms'))}")
        print(f"  Icon ID:            {details.get('icon_id')}")
    return 0


def cmd_permissions(client: BridgeClient, args: argparse.Namespace) -> int:
    pkg_name = args.package_name
    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print(f"Querying permissions for: {pkg_name}...")
        try:
            data = client.get_permissions(pkg_name)
        except BridgeError as e:
            if e.code == "APP_NOT_FOUND":
                print(f"\n[ERROR] Application '{pkg_name}' is not installed on device.")
                return 1
            raise

        total_req = data.get("total_requested", 0)
        total_grant = data.get("total_granted", 0)
        total_den = data.get("total_denied", 0)
        req_perms = data.get("requested_permissions", [])
        decl_perms = data.get("declared_permissions", [])

        print(f"\n--- Permissions for {pkg_name} ---")
        print(f"  Summary: {total_req} requested, {total_grant} granted, {total_den} denied\n")

        if req_perms:
            print(f"{'#':<4} {'Status':<10} {'Protection':<16} {'Permission Name'}")
            print("-" * 80)
            for i, p in enumerate(req_perms, 1):
                status = "GRANTED" if p.get("granted") else "DENIED"
                prot = p.get("protection_level", "unknown")
                perm = p.get("permission", "")
                print(f"{i:<4} {status:<10} {prot:<16} {perm}")
        else:
            print("  No requested permissions.")

        if decl_perms:
            print(f"\nDeclared Permissions ({len(decl_perms)}):")
            for p in decl_perms:
                print(f"  - {p.get('permission')} (protection: {p.get('protection_level')})")

    return 0


def cmd_icon(client: BridgeClient, args: argparse.Namespace) -> int:
    pkg_name = args.package_name
    size = args.size
    fmt = args.format.lower()

    filename = args.output or os.path.join(args.output_dir, f"{pkg_name}_{size}.{fmt}")

    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print(f"Requesting icon for '{pkg_name}' (size={size}, format={fmt})...")
        try:
            status, result = client.get_icon(pkg_name, requested_size=size, preferred_format=fmt)
        except BridgeError as e:
            if e.code == "APP_NOT_FOUND":
                print(f"\n[ERROR] Package '{pkg_name}' is not installed on device.")
                return 1
            elif e.code == "ICON_NOT_FOUND":
                print(f"\n[ERROR] Icon extraction failed for '{pkg_name}'.")
                return 1
            raise

        if status == "binary":
            assert isinstance(result, BinaryIconFrame)
            is_valid, validation_msg = validate_image_bytes(result.mime_type, result.image_bytes)

            os.makedirs(os.path.dirname(os.path.abspath(filename)), exist_ok=True)
            with open(filename, "wb") as f:
                f.write(result.image_bytes)

            print("\nReceived Icon Frame:")
            print(f"  Request ID:        {result.request_id}")
            print(f"  MIME Type:         {result.mime_type}")
            print(f"  Dimensions:        {result.width}x{result.height}")
            print(f"  Payload Size:      {len(result.image_bytes)} bytes")
            print(f"  Icon ID:           {result.icon_id}")
            print(f"  Signature Check:   {'[PASS] ' + validation_msg if is_valid else '[FAIL] ' + validation_msg}")
            print(f"  Saved to:          {os.path.abspath(filename)}")

            if not is_valid:
                return 1
        else:
            print(f"\nReceived not_modified response: {result}")

    return 0


def cmd_icon_test(client: BridgeClient, args: argparse.Namespace) -> int:
    pkg_name = args.package_name
    size = args.size
    fmt = args.format.lower()

    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print(f"\n=== Step 1: Initial Icon Retrieval for '{pkg_name}' ===")
        status1, result1 = client.get_icon(pkg_name, requested_size=size, preferred_format=fmt)

        if status1 != "binary" or not isinstance(result1, BinaryIconFrame):
            print(f"[FAIL] Expected binary frame on first request, got: {status1} ({result1})")
            return 1

        icon_id = result1.icon_id
        print(f"[PASS] Received binary icon ({len(result1.image_bytes)} bytes, icon_id={icon_id})")

        print(f"\n=== Step 2: Conditional Icon Retrieval (if_none_match='{icon_id}') ===")
        status2, result2 = client.get_icon(pkg_name, requested_size=size, preferred_format=fmt, if_none_match=icon_id)

        if status2 == "not_modified":
            print(f"[PASS] Received 'not_modified' response: {result2}")
        else:
            print(f"[FAIL] Expected 'not_modified' response, got: {status2}")
            return 1

        print(f"\n=== Step 3: Conditional Icon Retrieval with Mismatched Hash ===")
        status3, result3 = client.get_icon(pkg_name, requested_size=size, preferred_format=fmt, if_none_match="sha256:dummy-outdated-hash")

        if status3 == "binary" and isinstance(result3, BinaryIconFrame):
            print(f"[PASS] Correctly returned binary frame on hash mismatch ({len(result3.image_bytes)} bytes)")
        else:
            print(f"[FAIL] Expected binary frame on hash mismatch, got: {status3}")
            return 1

    print("\n[SUCCESS] Icon retrieval and caching test passed!")
    return 0


def cmd_test_concurrency(client: BridgeClient, args: argparse.Namespace) -> int:
    num_requests = args.count or 10
    print(f"Connecting to {client.host}:{client.port}...")
    with client:
        print(f"Sending {num_requests} concurrent multiplexed requests...")
        # Prepare mixed requests
        requests: list[tuple[str, dict[str, Any]]] = []
        for i in range(num_requests):
            if i % 4 == 0:
                requests.append(("ping", {"timestamp_ms": 1000 + i}))
            elif i % 4 == 1:
                requests.append(("get_capabilities", {}))
            elif i % 4 == 2:
                requests.append(("get_apps", {"include_system": False, "launchable_only": True}))
            else:
                requests.append(("get_permissions", {"package_name": "com.android.settings"}))

        start_time = time.perf_counter()
        responses = client.run_concurrent_requests(requests)
        elapsed_ms = (time.perf_counter() - start_time) * 1000

        print(f"\nReceived all {len(responses)} responses in {elapsed_ms:.2f} ms")
        if len(responses) != num_requests:
            print(f"[FAIL] Expected {num_requests} responses, received {len(responses)}")
            return 1

        for req_id, (frame_type, resp) in responses.items():
            if frame_type == FRAME_JSON:
                action = resp.get("action")
                success = resp.get("success")
                outcome = "OK" if success else resp.get("error", {}).get("code")
                print(f"  [PASS] Request {req_id[:8]}... ({action}): {outcome}")
            elif frame_type == FRAME_BINARY:
                print(f"  [PASS] Request {req_id[:8]}... (icon): binary frame received")

    print("\n[SUCCESS] Concurrency and request_id correlation test passed!")
    return 0


def cmd_test_all(client: BridgeClient, args: argparse.Namespace) -> int:
    print(f"============================================================")
    print(f"  A11yAdbUI Android Bridge End-to-End Test Suite")
    print(f"  Target: {client.host}:{client.port}")
    print(f"============================================================\n")

    results: list[tuple[str, str, str]] = []

    try:
        with client:
            # 1. ping
            print("1. Testing ping...")
            t0 = time.perf_counter()
            ping_resp = client.ping()
            pong = ping_resp.get("pong")
            if pong is True:
                results.append(("ping", "PASS", f"pong=true, uptime={ping_resp.get('bridge_uptime_ms')}ms"))
            else:
                results.append(("ping", "FAIL", f"Unexpected response: {ping_resp}"))

            # 2. get_capabilities
            print("2. Testing get_capabilities...")
            caps = client.get_capabilities()
            proto_ver = caps.get("protocol_version")
            icon_fmts = caps.get("icon_formats", [])
            capabilities_list = caps.get("capabilities", [])
            if proto_ver == 1 and "webp" in icon_fmts and "permissions" in capabilities_list:
                results.append(("get_capabilities", "PASS", f"proto_v={proto_ver}, caps={capabilities_list}"))
            else:
                results.append(("get_capabilities", "FAIL", f"Invalid capabilities: {caps}"))

            # 3. get_apps
            print("3. Testing get_apps...")
            apps_resp = client.get_apps(include_system=True, launchable_only=False)
            apps = apps_resp.get("apps", [])
            total_count = apps_resp.get("total_count", len(apps))
            if total_count > 0 and len(apps) > 0:
                results.append(("get_apps", "PASS", f"Found {total_count} apps"))
            else:
                results.append(("get_apps", "FAIL", "No applications returned"))

            # Select target app for details & icons
            target_pkg = None
            if apps:
                for app in apps:
                    if not app.get("is_system_app") and app.get("package_name"):
                        target_pkg = app["package_name"]
                        break
                if not target_pkg:
                    target_pkg = apps[0]["package_name"]

            if target_pkg:
                # 4. get_app
                print(f"4. Testing get_app for '{target_pkg}'...")
                app_details = client.get_app(target_pkg)
                if app_details.get("package_name") == target_pkg and app_details.get("icon_id"):
                    results.append(("get_app", "PASS", f"label='{app_details.get('label')}', icon_id={app_details.get('icon_id')[:16]}..."))
                else:
                    results.append(("get_app", "FAIL", f"Incomplete details: {app_details}"))

                # 5. get_permissions
                print(f"5. Testing get_permissions for '{target_pkg}'...")
                perms_resp = client.get_permissions(target_pkg)
                if perms_resp.get("package_name") == target_pkg:
                    results.append(("get_permissions", "PASS", f"requested={perms_resp.get('total_requested')}, granted={perms_resp.get('total_granted')}"))
                else:
                    results.append(("get_permissions", "FAIL", f"Invalid permissions response: {perms_resp}"))

                # 6. get_icon (WebP)
                print(f"6. Testing get_icon (WebP, 96px) for '{target_pkg}'...")
                status_webp, icon_webp = client.get_icon(target_pkg, requested_size=96, preferred_format="webp")
                if status_webp == "binary" and isinstance(icon_webp, BinaryIconFrame):
                    valid_webp, msg = validate_image_bytes(icon_webp.mime_type, icon_webp.image_bytes)
                    if valid_webp and icon_webp.width == 96:
                        results.append(("get_icon (WebP)", "PASS", f"{len(icon_webp.image_bytes)} bytes, {icon_webp.width}x{icon_webp.height}"))
                    else:
                        results.append(("get_icon (WebP)", "FAIL", f"Validation failed: {msg}"))
                else:
                    results.append(("get_icon (WebP)", "FAIL", f"Expected binary frame, got {status_webp}"))

                # 7. get_icon (PNG)
                print(f"7. Testing get_icon (PNG, 96px) for '{target_pkg}'...")
                status_png, icon_png = client.get_icon(target_pkg, requested_size=96, preferred_format="png")
                if status_png == "binary" and isinstance(icon_png, BinaryIconFrame):
                    valid_png, msg = validate_image_bytes(icon_png.mime_type, icon_png.image_bytes)
                    if valid_png and icon_png.mime_type == "image/png":
                        results.append(("get_icon (PNG)", "PASS", f"{len(icon_png.image_bytes)} bytes, PNG signature verified"))
                    else:
                        results.append(("get_icon (PNG)", "FAIL", f"PNG validation failed: {msg}"))
                else:
                    results.append(("get_icon (PNG)", "FAIL", f"Expected binary frame, got {status_png}"))

                # 8. icon caching (if_none_match)
                print(f"8. Testing conditional icon caching (if_none_match)...")
                if isinstance(icon_webp, BinaryIconFrame):
                    status_nm, res_nm = client.get_icon(target_pkg, requested_size=96, preferred_format="webp", if_none_match=icon_webp.icon_id)
                    if status_nm == "not_modified" and res_nm.get("not_modified") is True:
                        results.append(("icon_caching (if_none_match)", "PASS", "not_modified: true confirmed"))
                    else:
                        results.append(("icon_caching (if_none_match)", "FAIL", f"Unexpected response: {status_nm} {res_nm}"))

            # 9. Concurrency
            print("9. Testing concurrency & multiplexing...")
            conc_requests = [("ping", {"timestamp_ms": 100 + i}) for i in range(5)]
            conc_res = client.run_concurrent_requests(conc_requests)
            if len(conc_res) == 5:
                results.append(("concurrency", "PASS", "5/5 concurrent responses correlated"))
            else:
                results.append(("concurrency", "FAIL", f"Expected 5 responses, got {len(conc_res)}"))

    except Exception as e:
        results.append(("Connection/Execution", "FAIL", str(e)))

    print("\n" + "=" * 65)
    print("  TEST RUN SUMMARY")
    print("=" * 65)
    all_passed = True
    for test_name, status, details in results:
        status_str = f"[{status}]"
        print(f"  {status_str:<8} {test_name:<30} {details}")
        if status != "PASS":
            all_passed = False
    print("=" * 65)

    if all_passed and len(results) >= 7:
        print("\nAll end-to-end tests PASSED successfully!\n")
        return 0
    else:
        print("\nSome tests FAILED or did not complete.\n")
        return 1


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="python -m bridge_test_client",
        description="A11yAdbUI Android Bridge Protocol v1 Standalone Test Client",
    )
    parser.add_argument("--host", default="127.0.0.1", help="Target host (default: 127.0.0.1)")
    parser.add_argument("--port", type=int, default=8765, help="ADB forwarded port (default: 8765)")
    parser.add_argument("--timeout", type=float, default=10.0, help="Socket timeout in seconds (default: 10.0)")

    subparsers = parser.add_subparsers(dest="command", help="Available subcommands")

    # ping
    subparsers.add_parser("ping", help="Send ping request to verify bridge responsiveness")

    # capabilities
    subparsers.add_parser("capabilities", help="Query bridge capabilities and supported formats")

    # apps
    apps_p = subparsers.add_parser("apps", help="List installed applications")
    scope_g = apps_p.add_mutually_exclusive_group()
    scope_g.add_argument("--user-only", action="store_true", help="List user applications only (default)")
    scope_g.add_argument("--include-system", action="store_true", help="List user and system applications")
    scope_g.add_argument("--system-only", action="store_true", help="List system applications only")
    apps_p.add_argument("--exclude-disabled", action="store_true", help="Exclude disabled packages")
    launch_g = apps_p.add_mutually_exclusive_group()
    launch_g.add_argument("--launchable-only", action="store_true", help="List launchable apps only (default)")
    launch_g.add_argument("--all-apps", "--not-launchable", action="store_true", help="Also list apps that have no launcher icon")
    apps_p.add_argument("--sort-by", choices=["label", "package_name"], default="label", help="Sort field (default: label)")
    apps_p.add_argument("--sort-order", choices=["asc", "desc"], default="asc", help="Sort order (default: asc)")
    apps_p.add_argument("--limit", type=int, default=50, help="Maximum number of apps to display (default: 50, 0=all)")

    # app
    app_p = subparsers.add_parser("app", help="Get metadata for a single application")
    app_p.add_argument("package_name", help="Package name (e.g. com.android.settings)")

    # permissions
    perms_p = subparsers.add_parser("permissions", help="Inspect requested and declared permissions for a package")
    perms_p.add_argument("package_name", help="Package name (e.g. com.android.settings)")

    # icon
    icon_p = subparsers.add_parser("icon", help="Retrieve application visual icon (WebP/PNG)")
    icon_p.add_argument("package_name", help="Package name")
    icon_p.add_argument("--size", type=int, default=96, help="Requested icon dimension in pixels (default: 96)")
    icon_p.add_argument("--format", choices=["webp", "png"], default="webp", help="Preferred format (default: webp)")
    icon_p.add_argument("--output", help="Output file path (default: output/<package>_<size>.<format>)")
    icon_p.add_argument("--output-dir", default="output", help="Directory to save icons into (default: output)")

    # icon-test
    icon_test_p = subparsers.add_parser("icon-test", help="Test icon retrieval and conditional if_none_match caching")
    icon_test_p.add_argument("package_name", help="Package name")
    icon_test_p.add_argument("--size", type=int, default=96, help="Requested size (default: 96)")
    icon_test_p.add_argument("--format", choices=["webp", "png"], default="webp", help="Preferred format (default: webp)")

    # test-concurrency
    conc_p = subparsers.add_parser("test-concurrency", help="Test concurrent multiplexed requests on single socket")
    conc_p.add_argument("--count", type=int, default=10, help="Number of concurrent requests (default: 10)")

    # test-all
    subparsers.add_parser("test-all", help="Run full automated end-to-end test suite")

    args = parser.parse_args(argv)

    if not args.command:
        parser.print_help()
        return 0

    client = BridgeClient(host=args.host, port=args.port, timeout=args.timeout)

    try:
        if args.command == "ping":
            return cmd_ping(client, args)
        elif args.command == "capabilities":
            return cmd_capabilities(client, args)
        elif args.command == "apps":
            return cmd_apps(client, args)
        elif args.command == "app":
            return cmd_app(client, args)
        elif args.command == "permissions":
            return cmd_permissions(client, args)
        elif args.command == "icon":
            return cmd_icon(client, args)
        elif args.command == "icon-test":
            return cmd_icon_test(client, args)
        elif args.command == "test-concurrency":
            return cmd_test_concurrency(client, args)
        elif args.command == "test-all":
            return cmd_test_all(client, args)
        else:
            parser.print_help()
            return 1
    except (ConnectionError, TimeoutError, EOFError) as e:
        print(f"\n[CONNECTION ERROR] {e}")
        return 1
    except (FramingError, ProtocolError) as e:
        print(f"\n[FRAMING ERROR] {e}")
        return 1
    except BridgeError as e:
        print(f"\n[BRIDGE ERROR] {e.code}: {e.message}")
        if e.details:
            print(f"  Details: {e.details}")
        return 1
    except Exception as e:
        print(f"\n[ERROR] Unexpected error: {e}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
