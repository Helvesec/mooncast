"""Privacy policy entry point and localized destinations for Android TV."""

from pathlib import Path
import unittest
import xml.etree.ElementTree as ET


APP = Path(__file__).resolve().parents[1] / 'app/src/main'
JAVA = APP / 'java/tv/mooncast/receiver'
ANDROID = '{http://schemas.android.com/apk/res/android}'


class PrivacyPolicyTest(unittest.TestCase):
    def test_home_card_opens_the_policy_inside_mooncast(self):
        card = ET.parse(APP / 'res/layout/home_card.xml')
        button = card.find(
            f'.//tv.mooncast.receiver.card.CardButton[@{ANDROID}id="@+id/home_privacy_policy"]'
        )
        self.assertIsNotNone(button, 'The TV home card should offer the privacy policy')
        self.assertEqual(button.get(ANDROID + 'text'), '@string/privacy_policy')

        home = (JAVA / 'HomeCardViews.java').read_text(encoding='utf-8')
        self.assertRegex(home, r'CardButton privacyPolicy\s*=\s*'
                               r'texts\.findViewById\(R\.id\.home_privacy_policy\);')
        self.assertIn('privacyPolicy.setOnClickListener(view -> openPrivacyPolicy.run());', home)

        manifest = ET.parse(APP / 'AndroidManifest.xml')
        activity = manifest.find(
            f'./application/activity[@{ANDROID}name=".PrivacyPolicyActivity"]'
        )
        self.assertIsNotNone(activity, 'The policy should open in a dedicated activity')
        self.assertEqual(activity.get(ANDROID + 'exported'), 'false')
        policy = (JAVA / 'PrivacyPolicyActivity.java').read_text(encoding='utf-8')
        self.assertIn('getString(R.string.privacy_policy_url)', policy)
        self.assertIn('page.loadUrl(', policy)

    def test_opening_policy_keeps_home_answers_until_back(self):
        home = (JAVA / 'MainActivity.java').read_text(encoding='utf-8')
        self.assertRegex(home, r'new HomeCardViews\(this, findViewById\(R\.id\.home_shade\),\s*'
                               r'this::press,\s*\(\) -> \{\s*'
                               r'startActivity\(new Intent\(this, PrivacyPolicyActivity\.class\)\);\s*'
                               r'answers\.cardOpened\(\);\s*\}\);',
                         'Returning from the policy should preserve the answers of the home card')

    def test_webview_decodes_the_published_policy_contact(self):
        policy = (JAVA / 'PrivacyPolicyActivity.java').read_text(encoding='utf-8')
        self.assertIn('page.getSettings().setJavaScriptEnabled(true);', policy,
                      'The published policy needs its email decoder in the TV WebView')

    def test_policy_uses_the_published_page_in_both_languages(self):
        for values, label, url in (
            ('values', 'Privacy policy', 'https://mooncast.dev/en/privacy/'),
            ('values-fr', 'Politique de confidentialité', 'https://mooncast.dev/confidentialite/'),
        ):
            with self.subTest(values=values):
                resource = APP / 'res' / values / 'privacy_policy.xml'
                self.assertTrue(resource.is_file(), 'Missing localized privacy resources')
                strings = ET.parse(resource)
                self.assertEqual(strings.findtext('./string[@name="privacy_policy"]'), label)
                self.assertEqual(strings.findtext('./string[@name="privacy_policy_url"]'), url)


if __name__ == '__main__':
    unittest.main()
