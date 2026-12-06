"""Address checks so the browser never reaches internal or non-web addresses."""

from __future__ import annotations

import asyncio
import ipaddress
import socket
from typing import Awaitable, Callable, Iterable
from urllib.parse import urlsplit

Resolver = Callable[[str], Awaitable[Iterable[str]]]


async def system_resolver(host: str) -> list[str]:
    """IP addresses for a host name, using the operating system's resolver."""
    loop = asyncio.get_running_loop()
    infos = await loop.getaddrinfo(host, None, type=socket.SOCK_STREAM)
    return [info[4][0] for info in infos]


def is_public_ip(value: str) -> bool:
    address = ipaddress.ip_address(value.split("%", 1)[0])
    if isinstance(address, ipaddress.IPv6Address) and address.ipv4_mapped:
        address = address.ipv4_mapped
    return address.is_global and not address.is_multicast


async def is_allowed_url(url: str, resolver: Resolver = system_resolver, allow_private: bool = False) -> bool:
    """True for http(s) URLs without credentials whose host resolves only to public addresses."""
    try:
        parts = urlsplit(url)
    except ValueError:
        return False
    if parts.scheme not in ("http", "https") or not parts.hostname or parts.username or parts.password:
        return False
    if allow_private:
        return True
    try:
        addresses = list(await resolver(parts.hostname))
    except (OSError, UnicodeError):
        return False
    return bool(addresses) and all(is_public_ip(address) for address in addresses)
