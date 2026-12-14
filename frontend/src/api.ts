import axios from "axios";
import { QueryClient } from "@tanstack/react-query";
export const queries = new QueryClient({
  defaultOptions: { queries: { retry: false, staleTime: 10000 } },
});
export type Session = {
  name: string;
  role: string;
  accessToken: string;
  refreshToken: string;
};
let session: Session | null = null;
export function setSession(value: Session | null) {
  queries.clear();
  session = value;
}
export const api = axios.create({ baseURL: "/api/v1", timeout: 45000 });
api.interceptors.request.use((config) => {
  if (session) config.headers.Authorization = "Bearer " + session.accessToken;
  return config;
});
let rotation: Promise<Session> | undefined;
api.interceptors.response.use(
  (r) => r,
  async (error) => {
    const config = error.config,
      current = session;
    if (
      error.response?.status !== 401 ||
      !current ||
      config.retried ||
      config.url.startsWith("/auth/")
    )
      throw error;
    config.retried = true;
    rotation ??= axios
      .post("/api/v1/auth/refresh", { refreshToken: current.refreshToken })
      .then((r) => r.data.data as Session)
      .finally(() => {
        rotation = undefined;
      });
    try {
      const fresh = await rotation;
      if (session === current) session = fresh;
      if (session !== fresh) throw error;
      return api(config);
    } catch (e) {
      if (session === current) {
        setSession(null);
        window.dispatchEvent(new Event("signed-out"));
      }
      throw e;
    }
  },
);
export const get = async (path: string) => (await api.get(path)).data.data;
export const post = async (path: string, body?: unknown) =>
  (
    await api.post(
      path,
      body,
      path === "/policies" || path === "/claims"
        ? { headers: { "Idempotency-Key": crypto.randomUUID() } }
        : undefined,
    )
  ).data.data;
export function message(e: unknown) {
  return axios.isAxiosError(e)
    ? e.response?.data?.message || "The request could not be completed."
    : e instanceof Error
      ? e.message
      : "Unexpected error";
}
