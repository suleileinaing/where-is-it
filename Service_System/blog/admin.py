from django.contrib import admin
from .models import Post, PostObject


class PostObjectInline(admin.TabularInline):
    model = PostObject
    extra = 0
    readonly_fields = ['object_class', 'last_seen_at', 'boxes']
    can_delete = False

    def has_add_permission(self, request, obj=None):
        return False


@admin.register(Post)
class PostAdmin(admin.ModelAdmin):
    list_display = ['id', 'title', 'source_type', 'camera_name', 'last_seen_at']
    list_filter = ['source_type']
    inlines = [PostObjectInline]

    def get_readonly_fields(self, request, obj=None):
        if obj and obj.source_type:
            return ['image', 'source_type', 'camera_name', 'last_seen_at']
        return []
