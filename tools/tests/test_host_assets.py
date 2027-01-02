import unittest
from test_release import r


class HostAssetsTest(unittest.TestCase):
    def test_shared_host_assets_pass(self):
        r.validate_host_assets(['classes.dex', 'assets/', 'assets/market/sources.json',
                                'assets/release-notes/current-version.txt', 'assets/www/hub.html',
                                'assets/www/handheld.html', 'assets/www/host-game-audio.js'])

    def test_application_artwork_and_payloads_are_rejected(self):
        for name in ['assets/hall-icons/game.png', 'assets/detail-art/demo/picture.png',
                     'assets/apps/demo.wba', 'assets/demo.nes', 'assets/arbitrary-picture.png']:
            with self.subTest(name=name), self.assertRaises(r.ReleaseError):
                r.validate_host_assets(['classes.dex', name])
