#!/usr/bin/env python3
"""Unit tests for patch-ceph-interop-config.py.

Run:
    python3 scripts/test_patch_ceph_interop_config.py
    python3 -m unittest scripts.test_patch_ceph_interop_config
"""
from __future__ import annotations

import importlib.util
import unittest
from pathlib import Path
from typing import Any


def _load_patch_module():
    path = Path(__file__).resolve().parent / "patch-ceph-interop-config.py"
    spec = importlib.util.spec_from_file_location("patch_ceph_interop_config", path)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


patch = _load_patch_module()


def _minimal_args(**overrides: Any) -> dict[str, Any]:
    args: dict[str, Any] = {
        "product": "odf",
        "openshift_profile": "ocp-4.20-default",
        "service_profile": "stable-4.20",
        "infra_profile": "qe_eu",
        "ocp_version": "4.20.0",
        "volume_profile": "osd-3x50gb",
        "storage_profile": "odf-3x50gi",
        "device_count": 3,
        "device_size": 50,
        "worker_count": 3,
    }
    args.update(overrides)
    return args


class TestPatchIbmProfile(unittest.TestCase):
    def test_rebuilds_from_defaults_when_base_has_stale_resource_group(self) -> None:
        config = {
            "ibm_cloud": {
                "profiles": {
                    "qe_eu": {
                        "resource_group": "qe-infra",
                        "vpc_name": "stale-vpc",
                        "ssh_key_names": ["ceph-qe-sa-svc-fips"],
                        "region": "us-south",
                        "worker": {"profile": "bx2-8x32", "volume_profile": "old"},
                    }
                }
            }
        }
        patch.patch_configuration(config, _minimal_args())
        ibm = config["ibm_cloud"]["profiles"]["qe_eu"]

        self.assertEqual(ibm["resource_group"], "qe")
        self.assertEqual(ibm["vpc_name"], "vpc-ceph-integration")
        self.assertEqual(ibm["region"], "eu-de")
        self.assertEqual(
            ibm["ssh_key_names"],
            list(patch.DEFAULT_IBM_QE_EU["ssh_key_names"]),
        )
        self.assertEqual(ibm["worker"]["volume_profile"], "osd-3x50gb")
        self.assertEqual(ibm["worker"]["profile"], "bx2-16x64")
        self.assertEqual(ibm["cos_region"], "au-syd")

    def test_job_args_overlay_region_vpc_and_optional_resource_group(self) -> None:
        config: dict[str, Any] = {}
        patch.patch_configuration(
            config,
            _minimal_args(
                ibm_region="eu-gb",
                vpc_name="vpc-custom",
                resource_group="qe-custom",
            ),
        )
        ibm = config["ibm_cloud"]["profiles"]["qe_eu"]
        self.assertEqual(ibm["region"], "eu-gb")
        self.assertEqual(ibm["vpc_name"], "vpc-custom")
        self.assertEqual(ibm["resource_group"], "qe-custom")

    def test_missing_base_profile_still_gets_defaults(self) -> None:
        config: dict[str, Any] = {}
        patch.patch_configuration(config, _minimal_args())
        ibm = config["ibm_cloud"]["profiles"]["qe_eu"]
        self.assertEqual(ibm["resource_group"], patch.DEFAULT_IBM_QE_EU["resource_group"])
        self.assertEqual(ibm["credential_profile"], "ibm_qe")


if __name__ == "__main__":
    unittest.main()
