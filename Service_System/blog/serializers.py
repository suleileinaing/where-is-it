import json
import math

from rest_framework import serializers
from .models import Post, PostObject


class PostObjectSerializer(serializers.ModelSerializer):
    boxes = serializers.ListField(
        child=serializers.ListField(
            child=serializers.FloatField(min_value=0, max_value=1), min_length=4, max_length=4,
        ), allow_empty=False,
    )

    class Meta:
        model = PostObject
        fields = ['object_class', 'last_seen_at', 'boxes']

    def validate_object_class(self, value):
        return value.lower()

    def validate_boxes(self, value):
        for x1, y1, x2, y2 in value:
            if not all(math.isfinite(v) for v in [x1, y1, x2, y2]) or x1 >= x2 or y1 >= y2:
                raise serializers.ValidationError('Boxes must have finite, ordered coordinates.')
        return value


class PostSerializer(serializers.ModelSerializer):
    objects = PostObjectSerializer(source='sightings', many=True, read_only=True)
    # Multipart requests carry JSON metadata beside one JPEG upload.
    objects_json = serializers.CharField(write_only=True, required=False)

    class Meta:
        model = Post
        fields = [
            'id', 'author', 'title', 'text', 'created_date', 'published_date',
            'image', 'source_type', 'last_seen_at', 'camera_name', 'objects', 'objects_json',
        ]
        read_only_fields = ['author', 'created_date', 'published_date', 'last_seen_at']

    def validate(self, attrs):
        source = attrs.get('source_type', self.instance.source_type if self.instance else '')
        if self.instance:
            for field in ['source_type', 'camera_name']:
                if field in attrs and attrs[field] != getattr(self.instance, field):
                    raise serializers.ValidationError({field: 'History identity cannot be changed.'})
            if 'objects_json' in attrs:
                raise serializers.ValidationError({'objects_json': 'Snapshot metadata cannot be replaced.'})
            if source and 'image' in attrs:
                raise serializers.ValidationError({'image': 'A saved frame must keep its original image and coordinates.'})
        elif source:
            if not attrs.get('camera_name'):
                raise serializers.ValidationError({'camera_name': 'Required for a camera post.'})
            try:
                objects = json.loads(attrs.pop('objects_json', '[]'))
            except (ValueError, TypeError):
                raise serializers.ValidationError({'objects_json': 'Provide a JSON array.'})
            serializer = PostObjectSerializer(data=objects, many=True, allow_empty=False)
            serializer.is_valid(raise_exception=True)
            objects = serializer.validated_data
            names = [row['object_class'] for row in objects]
            if len(names) != len(set(names)):
                raise serializers.ValidationError({'objects_json': 'Group all boxes of a class into one entry.'})
            attrs['sightings'] = objects
        elif attrs.get('objects_json') or attrs.get('camera_name'):
            raise serializers.ValidationError({'source_type': 'Choose phone or cctv.'})
        else:
            attrs.pop('objects_json', None)
        return attrs

    def create(self, validated_data):
        objects = validated_data.pop('sightings', [])
        if objects:
            validated_data['last_seen_at'] = max(row['last_seen_at'] for row in objects)
        post = Post.objects.create(**validated_data)
        for row in objects:
            PostObject.objects.create(post=post, **row)
        return post
