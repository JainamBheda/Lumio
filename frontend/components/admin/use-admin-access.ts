"use client";

import { useEffect, useState } from "react";

import { sharedSession } from "@/lib/auth-api";
import { resolveAdminAccess, type AdminAccess } from "@/lib/admin-access";

/**
 * Whether the signed-in account is an administrator, checked with the backend on every mount. Components that
 * mount together share one request.
 */
export function useAdminAccess(): AdminAccess {
  const [access, setAccess] = useState<AdminAccess>("checking");
  useEffect(() => {
    let current = true;
    void resolveAdminAccess(() => sharedSession()).then((result) => {
      if (current) setAccess(result);
    });
    return () => {
      current = false;
    };
  }, []);
  return access;
}
