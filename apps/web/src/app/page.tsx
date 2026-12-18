"use client";
import { useEffect, useState } from "react";

type Me = { id: number; email: string; displayName: string; role: string };

export default function Home() {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    fetch("/api/me")
      .then((r) => (r.ok ? r.json() : null))
      .then(setMe)
      .finally(() => setLoading(false));
  }, []);

  if (loading) return <main style={{ padding: 32 }}>読み込み中…</main>;

  return (
    <main style={{ padding: 32 }}>
      {me ? (
        <p>こんにちは、{me.displayName} さん（{me.email} / {me.role}）</p>
      ) : (
        <a href="/oauth2/authorization/google">Google でログイン</a>
      )}
    </main>
  );
}
