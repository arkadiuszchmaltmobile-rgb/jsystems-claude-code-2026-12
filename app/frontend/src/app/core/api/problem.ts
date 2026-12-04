import { HttpErrorResponse } from '@angular/common/http';
import { ProblemDetail } from './models';

/** Extracts an RFC 9457 problem body from an HTTP error, if present. */
export function problemOf(error: unknown): ProblemDetail | null {
  if (error instanceof HttpErrorResponse && error.error && typeof error.error === 'object') {
    return error.error as ProblemDetail;
  }
  return null;
}

/** Polish message from a problem `detail`, or the fallback. */
export function problemMessage(error: unknown, fallback: string): string {
  return problemOf(error)?.detail ?? fallback;
}
