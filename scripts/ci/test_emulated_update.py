import unittest


class EmulatedRelease(unittest.TestCase):
    def test_explicit_origin_only(self):
        from emulator_delivery import requested
        self.assertTrue(requested('push','refs/heads/main','[emulator-release] 808 / 806'))
        for event, ref, message in [('workflow_dispatch','refs/heads/main','[emulator-release] 808'),
                                    ('push','refs/heads/main','docs'),
                                    ('push','refs/heads/fork','[emulator-release] 808')]:
            self.assertFalse(requested(event,ref,message))

    def test_proof_requires_every_target_and_the_right_file(self):
        from emulator_delivery import validate
        manifest={'phone':'a'*64, 'tv':'b'*64}
        validate(['phone','tv'],manifest,manifest)
        for actual in [{'phone':'a'*64}, {'phone':'b'*64,'tv':'a'*64}, {}, {'phone':'a','tv':'b'}]:
            with self.assertRaises(ValueError):
                validate(['phone','tv'],manifest,actual)

    def test_tv_native_tests_are_accounted_for(self):
        from emulator_delivery import cases
        import device
        native, tv = cases('tv-engine'), cases('tv')
        self.assertTrue(any(c.endswith('#compressedEngineReadsPrivateVideo') for c in native))
        self.assertTrue(any(c.endswith('#armPackageExplainsIncompatibleX86Bridge') for c in tv))
        self.assertTrue(any(c.endswith('#selectClipModeWithRemoteAndKeepItAcrossNavigation') for c in tv))
        self.assertCountEqual(native+tv,device.methods('TelevisionAndroidTest','tvAndroidTest'))
