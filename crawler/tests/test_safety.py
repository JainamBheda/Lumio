import asyncio

import pytest

from lumio_crawler.safety import is_allowed_url, is_public_ip


def resolving_to(*addresses):
    async def resolver(_host):
        return list(addresses)
    return resolver


@pytest.mark.parametrize("address,public", [
    ("93.184.216.34", True),
    ("2606:4700::1111", True),
    ("127.0.0.1", False),
    ("10.1.2.3", False),
    ("172.16.0.5", False),
    ("192.168.1.1", False),
    ("169.254.169.254", False),
    ("100.64.0.1", False),
    ("0.0.0.0", False),
    ("::1", False),
    ("fd00::1", False),
    ("fe80::1%eth0", False),
    ("::ffff:127.0.0.1", False),
    ("224.0.0.1", False),
])
def test_only_global_unicast_addresses_are_public(address, public):
    assert is_public_ip(address) is public


def test_urls_need_a_web_scheme_no_credentials_and_only_public_addresses():
    public = resolving_to("93.184.216.34")
    check = lambda url, resolver=public: asyncio.run(is_allowed_url(url, resolver))
    assert check("https://careers.example.com/jobs")
    assert not check("file:///etc/passwd")
    assert not check("ftp://careers.example.com/")
    assert not check("https://user:secret@careers.example.com/")
    assert not check("https://careers.example.com/", resolving_to("93.184.216.34", "10.0.0.1"))
    assert not check("https://careers.example.com/", resolving_to())


def test_unresolvable_hosts_are_refused_and_private_hosts_allowed_only_when_asked():
    async def failing(_host):
        raise OSError("no such host")
    assert not asyncio.run(is_allowed_url("https://nowhere.invalid/", failing))
    assert asyncio.run(is_allowed_url("http://127.0.0.1:8000/", resolving_to("127.0.0.1"), allow_private=True))
