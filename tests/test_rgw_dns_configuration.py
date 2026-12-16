"""Regression for RGW #31: cluster records must belong to the selected DNS zone."""
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('patch_config', Path(__file__).resolve().parents[1] / 'scripts/patch-ceph-interop-config.py')
patcher = importlib.util.module_from_spec(spec)
spec.loader.exec_module(patcher)


class DNSConfigurationTests(unittest.TestCase):
    def args(self, product='odf', **extra):
        return dict(product=product, openshift_profile='ocp-test', service_profile='service-test',
                    storage_profile='storage-test', volume_profile='vol-test', **extra)

    def test_fdf_and_odf_replace_old_domain_and_stale_zone_together(self):
        for product in ['odf', 'fdf']:
            with self.subTest(product=product):
                config={'aws': {'profiles': {'route53_qe': {'hosted_zone_name': 'ceph-qe.rh-ocs.com',
                    'hosted_zone_id': 'OLD', 'region': 'us-east-1', 'credential_profile': 'qe'},
                    'other': {'unchanged': True}}}}
                patcher.patch_configuration(config, self.args(product))
                domain=config['openshift']['profiles']['ocp-test']['base_domain']
                zone=config['aws']['profiles']['route53_qe']
                self.assertEqual(domain, 'makestoragegreatagain.com')
                self.assertEqual(zone['hosted_zone_name'], domain)
                self.assertEqual(zone['hosted_zone_id'], 'Z6VYUMDC1J4D2')
                self.assertEqual(zone['credential_profile'], 'qe')
                self.assertEqual(config['aws']['profiles']['other'], {'unchanged': True})

    def test_missing_aws_profile_is_created_with_matching_defaults(self):
        config={}
        patcher.patch_configuration(config, self.args())
        zone=config['aws']['profiles']['route53_qe']
        self.assertEqual(zone['hosted_zone_name'], config['openshift']['profiles']['ocp-test']['base_domain'])
        self.assertEqual(zone['hosted_zone_id'], 'Z6VYUMDC1J4D2')
        self.assertEqual(zone['region'], 'us-east-1')

    def test_explicit_domain_and_zone_pair_override_defaults(self):
        config={}
        patcher.patch_configuration(config, self.args(base_domain='example.com', hosted_zone_id='CUSTOM'))
        self.assertEqual(config['openshift']['profiles']['ocp-test']['base_domain'], 'example.com')
        zone=config['aws']['profiles']['route53_qe']
        self.assertEqual((zone['hosted_zone_name'], zone['hosted_zone_id']), ('example.com', 'CUSTOM'))


if __name__ == '__main__':
    unittest.main()
