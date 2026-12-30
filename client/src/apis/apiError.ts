import { isAxiosError } from 'axios';

// Only the API's public message belongs in the UI. Never stringify an entire error response.
export function apiErrorMessage(error: unknown, fallback: string): string {
  if (!isAxiosError<{ message?: unknown }>(error)) return fallback;
  const message = error.response?.data?.message;
  return typeof message === 'string' && message.trim() ? message : fallback;
}
