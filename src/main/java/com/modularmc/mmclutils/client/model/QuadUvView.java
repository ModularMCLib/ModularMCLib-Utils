package com.modularmc.mmclutils.client.model;

/**
 * 为使用不同顶点存储格式的四边形提供统一的图集 UV 读取方式。
 * 复用视图的调用者须在视图移动到下一个四边形前读完坐标。
 */
public interface QuadUvView {

    /** 返回指定顶点归一化后的图集横坐标，索引范围为零至三。 */
    float u(int vertex);

    /** 返回指定顶点归一化后的图集纵坐标，索引范围为零至三。 */
    float v(int vertex);
}
