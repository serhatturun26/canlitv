class CategoryModel {
  final String categoryId;
  final String categoryName;

  CategoryModel({required this.categoryId, required this.categoryName});

  factory CategoryModel.fromJson(Map<String, dynamic> json) {
    return CategoryModel(
      categoryId: json['category_id'].toString(),
      categoryName: json['category_name'] ?? 'İsimsiz',
    );
  }
}

class ChannelModel {
  final String streamId;
  final String name;
  final String streamIcon;
  final String streamUrl;

  ChannelModel({
    required this.streamId,
    required this.name,
    required this.streamIcon,
    required this.streamUrl,
  });
}
