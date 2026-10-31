/**
 * Video Use Cases Package
 *
 * This package contains all use cases related to video operations in Videomator.
 * Each use case encapsulates a single business logic operation and coordinates
 * between the presentation layer (ViewModels) and the data layer (Repositories).
 *
 * Use Cases:
 * - [ImportVideoUseCase]: Import video files into video tracks
 * - [ExportVideoUseCase]: Render video projects to MP4
 * - [GenerateThumbnailUseCase]: Extract and persist video thumbnails
 *
 * Clip-level editing (move, trim, split, duplicate, delete) is non-destructive
 * and handled directly on the immutable project model by the editor ViewModel,
 * exactly like the audio side.
 */
package org.videomator.domain.usecase.video
