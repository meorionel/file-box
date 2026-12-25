"use client";

import { Icon } from "@iconify/react";
import networkIcon from "@iconify-icons/tabler/network";
import worldIcon from "@iconify-icons/tabler/world";
import { Link } from "react-router";
import { useLocation } from "react-router";

const pages = [
  { href: "/", label: "局域网", icon: networkIcon },
  { href: "/remote", label: "远程", icon: worldIcon },
];

export default function WorkspaceNavigation() {
  const pathname = useLocation().pathname;

  return (
    <nav className="workspace-navigation" aria-label="页面切换">
      {pages.map(({ href, label, icon }) => (
        <Link
          key={href}
          to={href}
          className="workspace-navigation-link"
          aria-label={label}
          title={label}
          aria-current={pathname === href ? "page" : undefined}
        >
          <Icon icon={icon} width={20} height={20} aria-hidden="true" />
        </Link>
      ))}
    </nav>
  );
}
