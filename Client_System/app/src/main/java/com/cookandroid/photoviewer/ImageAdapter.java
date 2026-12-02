package com.cookandroid.photoviewer;

import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import java.util.ArrayList;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import java.util.function.Consumer;

public class ImageAdapter
        extends RecyclerView.Adapter<ImageAdapter.ImageViewHolder> {

    private final long currentUserId;
    private final String selectedClass;

    private final List<PhotoPost> imageList;

    private final Runnable onDetailClosed;

    private final Consumer<PhotoPost> onDeleteRequested;
    public ImageAdapter(
            List<PhotoPost> imageList,
            Runnable onDetailClosed,
            long currentUserId,
            Consumer<PhotoPost> onDeleteRequested,
            String selectedClass
    ) {
        this.imageList = imageList;
        this.onDetailClosed = onDetailClosed;
        this.currentUserId = currentUserId;
        this.selectedClass = selectedClass;
        this.onDeleteRequested = onDeleteRequested;
    }

    @NonNull
    @Override
    public ImageViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType) {

        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_image, parent, false);

        return new ImageViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull ImageViewHolder holder,
            int position) {

        PhotoPost post = imageList.get(position);

        holder.imageView.setImageBitmap(post.highlightedImage(selectedClass));
        holder.caption.setText(post.sourceLabel() + " · " + post.formattedSeenAt(selectedClass));

        holder.imageView.setOnClickListener(v -> {
            View detail = LayoutInflater.from(v.getContext())
                    .inflate(R.layout.dialog_post_detail, null);

            TextView title = detail.findViewById(R.id.detailTitle);
            TextView text = detail.findViewById(R.id.detailText);
            ImageView image = detail.findViewById(R.id.detailImage);

            title.setText(post.title);
            Spinner objectChoice = detail.findViewById(R.id.detailObjectChoice);
            List<String> classes = new ArrayList<>();
            for (PhotoPost.Sighting object : post.objects) classes.add(object.objectClass);
            if (classes.isEmpty()) {
                objectChoice.setVisibility(View.GONE);
                image.setImageBitmap(post.image);
                image.setTag(post.image);
                text.setText(post.sourceLabel() + "\n" + post.text);
            } else {
                objectChoice.setAdapter(new ArrayAdapter<>(v.getContext(),
                        android.R.layout.simple_spinner_dropdown_item, classes));
                int initial = Math.max(0, classes.indexOf(selectedClass));
                objectChoice.setSelection(initial);
                java.util.function.Consumer<String> showObject = name -> {
                    Bitmap highlighted = post.highlightedImage(name);
                    image.setImageBitmap(highlighted);
                    image.setTag(highlighted);
                    text.setText("입력: " + post.sourceLabel() + "\n물건: " + name
                            + "\n마지막 발견: " + post.formattedSeenAt(name)
                            + "\n기록 번호: " + post.id);
                };
                showObject.accept(classes.get(initial));
                objectChoice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                        showObject.accept(classes.get(position));
                    }
                    @Override
                    public void onNothingSelected(AdapterView<?> parent) { }
                });
            }

            Button deleteButton = detail.findViewById(
                    R.id.btnDeletePost
            );

            boolean isOwner = currentUserId > 0
                    && post.authorId == currentUserId;

            deleteButton.setVisibility(
                    isOwner ? View.VISIBLE : View.GONE
            );


            image.setOnClickListener(imageView ->
                    showZoom(imageView.getContext(), (Bitmap) image.getTag())
            );

            SharedPreferences savedPosts =
                    v.getContext().getSharedPreferences(
                            "saved_posts",
                            Context.MODE_PRIVATE
                    );

            String savedKey = "post_" + post.id;

            Button favoriteButton = detail.findViewById(
                    R.id.btnFavorite
            );

            favoriteButton.setText(
                    savedPosts.getBoolean(savedKey, false)
                            ? "♥" : "♡"
            );

            favoriteButton.setOnClickListener(favoriteView -> {
                boolean newSavedState =
                        !savedPosts.getBoolean(savedKey, false);

                savedPosts.edit()
                        .putBoolean(savedKey, newSavedState)
                        .apply();

                favoriteButton.setText(
                        newSavedState ? "♥" : "♡"
                );
            });

            AlertDialog dialog =
                    new AlertDialog.Builder(v.getContext())
                            .setView(detail)
                            .create();

            detail.findViewById(R.id.btnCloseDetail)
                    .setOnClickListener(closeView ->
                            dialog.dismiss()
                    );

            dialog.setCanceledOnTouchOutside(true);
            dialog.setOnDismissListener(ignored -> {
                if (onDetailClosed != null) {
                    onDetailClosed.run();
                }
            });

            deleteButton.setOnClickListener(deleteView -> {
                new AlertDialog.Builder(v.getContext())
                        .setTitle("게시물 삭제")
                        .setMessage(
                                "이 게시물을 삭제하시겠습니까?\n"
                                        + "삭제 후에는 되돌릴 수 없습니다."
                        )
                        .setNegativeButton("취소", null)
                        .setPositiveButton("삭제", (confirmation, which) -> {
                            dialog.dismiss();
                            onDeleteRequested.accept(post);
                        })
                        .show();
            });

            dialog.show();

            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(
                        new ColorDrawable(Color.TRANSPARENT)
                );
            }
        });
    }

    @Override
    public int getItemCount() {
        return imageList.size();
    }

    public static class ImageViewHolder
            extends RecyclerView.ViewHolder {

        final ImageView imageView;
        final TextView caption;

        public ImageViewHolder(@NonNull View itemView) {
            super(itemView);
            imageView = itemView.findViewById(R.id.imageViewItem);
            caption = itemView.findViewById(R.id.imageCaption);
        }
    }

    private void showZoom(Context context, Bitmap bitmap) {
        Dialog zoomDialog = new Dialog(context);
        zoomDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        zoomDialog.setContentView(R.layout.dialog_photo_zoom);

        ZoomImageView zoomImage = zoomDialog.findViewById(
                R.id.zoomImage
        );
        zoomImage.setImageBitmap(bitmap);

        zoomDialog.findViewById(R.id.btnZoomIn)
                .setOnClickListener(v -> zoomImage.zoomIn());

        zoomDialog.findViewById(R.id.btnZoomOut)
                .setOnClickListener(v -> zoomImage.zoomOut());

        zoomDialog.findViewById(R.id.btnCloseZoom)
                .setOnClickListener(v -> zoomDialog.dismiss());

        zoomDialog.show();

        Window window = zoomDialog.getWindow();

        if (window != null) {
            window.setBackgroundDrawable(
                    new ColorDrawable(Color.BLACK)
            );

            window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
            );
        }
        zoomImage.post(() -> zoomImage.resetZoom());
    }
}