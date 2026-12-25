import unittest

import check_permissions

OWN = "io.github.richizo.gander.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"


def dump(*permissions, kind="uses-permission"):
    lines = ["package: io.github.richizo.gander", f"permission: {OWN}"]
    lines += [f"{kind}: name='{name}'" for name in permissions]
    return "\n".join(lines) + "\n"


class CheckPermissionsTest(unittest.TestCase):
    def test_accepts_only_the_private_receiver_permission(self):
        self.assertEqual(check_permissions.unexpected(dump(OWN)), [])

    def test_accepts_what_the_updater_needs(self):
        permissions = ("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES")
        self.assertEqual(check_permissions.unexpected(dump(OWN, *permissions)), [])

    def test_reports_a_permission_outside_the_list(self):
        self.assertEqual(
            check_permissions.unexpected(dump(OWN, "android.permission.CAMERA")),
            ["android.permission.CAMERA"],
        )

    def test_reports_permission_limited_to_newer_android(self):
        output = dump("android.permission.READ_SMS", kind="uses-permission-sdk-23")
        self.assertEqual(check_permissions.unexpected(output), ["android.permission.READ_SMS"])

    def test_refuses_output_that_is_not_a_permission_dump(self):
        with self.assertRaises(ValueError):
            check_permissions.unexpected("")


if __name__ == "__main__":
    unittest.main()
