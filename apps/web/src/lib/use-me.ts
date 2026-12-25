"use client";
import { useEffect, useState } from "react";
import { logout } from "./api";

export type Me = { id: number; email: string; displayName: string; role: string; teacher: boolean };

/** ログイン中の利用者。undefined = 確認中、null = 未ログイン */
export function useMe() {
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  useEffect(() => {
    fetch("/api/me")
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null)
      .then(setMe);
  }, []);
  return { me, signOut: () => logout().then(() => setMe(null)) };
}
