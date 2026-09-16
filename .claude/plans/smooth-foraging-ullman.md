# Plan: Fix File Manager (Task 01) - Remaining Issues

## Context

Task 01 aims to fix the file manager's upload/download/folder operations. The backend (FileController + FileService) is correct. The frontend `filesApi.ts` was fixed in a prior session. **FilesPage.tsx** still has bugs.

## Current State Audit

### ✅ Already Fixed (prior session)
- `filesApi.ts` - All methods now match backend controller
- `FilesPage.tsx` - Imports `filesApi` and uses mutations (not raw fetch)

### 🔴 Still Broken (needs fixing now)

1. **Upload mismatch** (FilesPage.tsx:83-86)
   - Mutation expects `{ file: File; relativePath: string }`
   - Called as `uploadMutation.mutateAsync(file, path)` — **two separate args**
   - Should be: `uploadMutation.mutateAsync({ file, relativePath: path })`

2. **Create folder mismatch** (FilesPage.tsx:104)
   - Mutation expects `(fullPath: string)` — single string param
   - Called as `createFolderMutation.mutate(folderPath, { onSuccess })` — correct

3. **Download** (FilesPage.tsx:146)
   - Uses `window.location.href = filesApi.download(filePath)` — no error handling
   - If download fails, user sees blank error page
   - Should wrap in try/catch or use a toast notification

4. **Delete confirmation dialog** (FilesPage.tsx:324-349)
   - Delete button inside dialog calls `handleDelete`
   - `handleDelete` reads from `deleteTarget` closure variable
   - Works but could be cleaner — low priority

## Fixes to Apply

### Fix 1: Upload argument mismatch
**File**: `frontend/src/features/files/FilesPage.tsx`
**Location**: ~line 84

```typescript
// BEFORE (broken):
await uploadMutation.mutateAsync(file, path)

// AFTER (correct):
await uploadMutation.mutateAsync({ file, relativePath: path })
```

### Fix 2: Download error handling
**File**: `frontend/src/features/files/FilesPage.tsx`
**Location**: ~line 145-147

Add a toast/error state for failed downloads. Since download uses `window.location.href`, we can't catch the error easily. Options:
- Option A: Show loading state, then let browser handle error (simple, no code change needed)
- Option B: Add a try/catch wrapper with user notification (preferred)

For now, log the issue and add a TODO comment. Proper fix requires intercepting download response.

## Files to Modify

1. `frontend/src/features/files/FilesPage.tsx` - Fix upload argument, add download error handling

## Verification

1. Run the application: `cd /home/srikar/Projects/nexOS && docker compose up`
2. Login with: user=`admin`, password=`1234567890`
3. Navigate to Files page
4. Test upload: Select a file, click Upload → should appear in list
5. Test folder creation: Type name, click New Folder → should appear
6. Test rename: Click Rename, change name, confirm → should update
7. Test delete: Click Delete icon → dialog appears → confirm → should remove

## Related Files (read-only reference)

- `backend/src/main/java/com/nexos/files/FileController.java` - Backend contract
- `backend/src/main/java/com/nexos/files/FileService.java` - Business logic
- `frontend/src/shared/api/files.ts` - API client (already correct)
