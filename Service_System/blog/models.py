from django.conf import settings
from django.db import models
from django.db import transaction
from django.db.models.signals import post_delete
from django.dispatch import receiver
from django.utils import timezone


class Post(models.Model):
    author = models.ForeignKey(
        settings.AUTH_USER_MODEL,
        on_delete=models.CASCADE,
    )
    title = models.CharField(max_length=200)
    text = models.TextField()
    created_date = models.DateTimeField(default=timezone.now)
    published_date = models.DateTimeField(
        blank=True,
        null=True,
    )
    image = models.ImageField(
        upload_to='blog_image/%Y/%m/%d/',
    )

    source_type = models.CharField(
        max_length=5, choices=[('cctv', 'CCTV'), ('phone', 'Phone')], default='', blank=True,
    )
    last_seen_at = models.DateTimeField(null=True, blank=True)
    camera_name = models.CharField(max_length=100, blank=True)

    def publish(self):
        self.published_date = timezone.now()
        self.save()

    def __str__(self):
        return self.title


class PostObject(models.Model):
    post = models.ForeignKey(Post, related_name='sightings', on_delete=models.CASCADE)
    object_class = models.CharField(max_length=80, db_index=True)
    last_seen_at = models.DateTimeField()
    # Normalized [x1, y1, x2, y2] boxes; several objects can share a class.
    boxes = models.JSONField(default=list)

    class Meta:
        ordering = ['-last_seen_at', '-id']
        constraints = [models.UniqueConstraint(
            fields=['post', 'object_class'], name='one_class_per_post',
        )]


@receiver(post_delete, sender=Post)
def delete_detection_image(sender, instance, **kwargs):
    # Delete the file only after the database deletion has committed.
    if instance.source_type and instance.image:
        storage = instance.image.storage
        name = instance.image.name
        transaction.on_commit(lambda: storage.delete(name))
